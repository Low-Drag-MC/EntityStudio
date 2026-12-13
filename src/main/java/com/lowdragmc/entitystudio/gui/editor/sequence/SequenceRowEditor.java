package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.runtime.camera.ShakeValue;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A sequence row with points on it: keys, or sections with a length (shots, animation sections, shakes). Picking,
 * dragging, box select, copy / paste and undo are {@link PointLaneEditor}'s, as for montage sections and clip notifies;
 * what a point carries is the row's {@link SequenceRowType} to say.
 *
 * <p>One editor for every kind of row (the clip editor has one per kind): the kinds differ only in their described
 * fields.
 */
public final class SequenceRowEditor extends PointLaneEditor<Point> {

    public static final SequenceRowEditor INSTANCE = new SequenceRowEditor(false);

    /**
     * For a row of numeric keys (a position, a property): starts collapsed and draws its curves faintly behind the
     * keys. Under it are the full curves ({@link SequenceCurveRowEditor}).
     */
    public static final SequenceRowEditor KEYED = new SequenceRowEditor(true);

    private final boolean keyed;

    private SequenceRowEditor(boolean keyed) {
        this.keyed = keyed;
    }

    /**
     * Both instances' rows count as siblings so a selection across sections and keys drags and deletes as one; told
     * apart by instance, a drag would leave the other instance's rows behind.
     */
    @Override
    protected boolean isSibling(ClipTrack row) {
        return row.editor() instanceof SequenceRowEditor;
    }

    /**
     * Expanded from the start except for numeric key rows: the only children of other rows are the drive rows an
     * effect section adds from Details, which would stay unseen under a collapsed row.
     */
    @Override
    public PointUIState<Point> createState() {
        PointUIState<Point> state = super.createState();
        state.expanded = !keyed;
        return state;
    }

    /** Faint curves behind a numeric key row: bare keys cannot show what happens between them. */
    @Override
    protected void drawBackdrop(
            ClipTimelineContext ctx, ClipTrack track, GuiGraphics graphics, float x, float y, float w, float h) {
        SequenceTracks.CurveRow curves = track instanceof SequenceTracks.TrackRow row ? row.curves() : null;
        if (curves != null) {
            SequenceCurveRowEditor.INSTANCE.drawThumbnail(ctx, graphics, curves, x, y, w, h);
        }
    }

    static Row rowOf(ClipTrack track) {
        return ((SequenceTracks.TrackRow) track).row();
    }

    /** For the calls handed a point and no track. */
    @Nullable
    private static Row rowOf(SequenceDocument document, Point point) {
        return point.owner;
    }

    @Override
    protected List<Point> points(ClipTimelineContext ctx, ClipTrack track) {
        return rowOf(track).points;
    }

    @Override
    protected float timeOf(Point point) {
        return point.time;
    }

    @Override
    protected float durationOf(Point point) {
        return point.duration;
    }

    @Override
    protected float minDuration() {
        return 0.05f;
    }

    @Override
    protected String labelOf(Point point) {
        Row row = point.owner;
        return row == null ? "" : row.type.labelOf(row, point);
    }

    @Override
    protected boolean alwaysLabelled() {
        return true;
    }

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement header = super.buildHeaderContent(ctx, track, state);
        Row row = rowOf(track);
        SequenceSettingsRowEditor.marked(ctx, header, row);
        if (row.type instanceof SequenceRowTypes.RigControlRow && ctx.writable()) {
            header.addChild(SequenceControlRigs.keyButton(
                    ctx, row, ctx.idPrefix() + "_key_" + ClipTimelineContext.safeKey(track)));
        }
        return header;
    }

    @Override
    protected Point addPoint(TimelineDocument document, ClipTrack track, float time) {
        Row row = rowOf(track);
        Point point = row.type.newPoint(row, time);
        // the first key on a post effect parameter starts at the effect's own value: a key at zero would be an
        // unasked-for change
        Float own = row.points.isEmpty() ? SequencePostEffects.ownValue((SequenceDocument) document, row) : null;
        if (own != null) {
            point.values.put("value", own);
        }
        // and on a material parameter or custom data channel at what the material or the renderer has
        float[] owns = row.points.isEmpty() ? SequenceMaterialRows.ownValues((SequenceDocument) document, row) : null;
        for (int i = 0; owns != null && i < owns.length; i++) {
            point.values.put(SequenceRowTypes.parameterChannel(i), owns[i]);
        }
        row.add(point);
        ((SequenceDocument) document).touch();
        return point;
    }

    @Override
    protected void movePoint(TimelineDocument document, Point point, float time) {
        float to = Math.max(0f, time);
        if (to == point.time) {
            return;
        }
        point.time = to;
        Row row = rowOf((SequenceDocument) document, point);
        if (row != null) {
            sort(row);
        }
        ((SequenceDocument) document).touch();
    }

    @Override
    protected void resizePoint(TimelineDocument document, Point point, float duration) {
        Row row = rowOf((SequenceDocument) document, point);
        float to = Math.max(row == null ? minDuration() : row.type.minDuration(), duration);
        if (to != point.duration) {
            point.duration = to;
            ((SequenceDocument) document).touch();
        }
    }

    @Override
    protected void removePoint(TimelineDocument document, Point point) {
        Row row = rowOf((SequenceDocument) document, point);
        if (row != null && row.points.remove(point)) {
            ((SequenceDocument) document).touch();
        }
    }

    private static void sort(Row row) {
        row.points.sort(Comparator.comparingDouble(point -> point.time));
    }

    @Override
    protected int pointColour(ClipTimelineContext ctx, Point point) {
        Row row = rowOf(SequenceEditorState.documentOf(ctx), point);
        return row == null ? 0xFFE0E0E0 : row.type.colour(row, point);
    }

    // undo snapshots the whole sequence as saved
    private record Snapshot(CompoundTag sequence, List<Float> times) {}

    @Override
    protected Object snapshot(TimelineDocument document) {
        SequenceDocument sequence = (SequenceDocument) document;
        List<Float> times = new ArrayList<>();
        for (Row row : sequence.allRows()) {
            collectTimes(row, times);
        }
        return new Snapshot(sequence.snapshot(), times);
    }

    private static void collectTimes(Row row, List<Float> times) {
        for (Point point : row.points) {
            times.add(point.time);
            times.add(point.duration);
        }
        for (Row child : row.children) {
            collectTimes(child, times);
        }
    }

    @Override
    protected void restore(TimelineDocument document, Object snapshot) {
        ((SequenceDocument) document).restore(((Snapshot) snapshot).sequence());
        SequencePostEffects.syncAll((SequenceDocument) document);
        SequenceControlRigs.syncAll((SequenceDocument) document);
        SequenceMaterialRows.syncAll((SequenceDocument) document);
    }

    @Override
    protected boolean sameTimes(Object a, Object b) {
        return sameFloats(((Snapshot) a).times(), ((Snapshot) b).times());
    }

    @Override
    protected void inspectOne(ClipTimelineContext ctx, ClipTrack track, Point point, ConfiguratorGroup group) {
        inspect(ctx, rowOf(track), point, group);
    }

    /** Details for a point picked on its lane, or as a key of the row's curves ({@link SequenceCurveRowEditor}). */
    void inspect(ClipTimelineContext ctx, Row row, Point point, ConfiguratorGroup group) {
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        // forceUpdate: the point is dragged on the lane, and the rows have to follow it
        NumberConfigurator at = new NumberConfigurator(
                "es.sequence.point.time",
                () -> point.time,
                value -> edit(ctx, "es.sequence.edit.move", () -> movePoint(document, point, value.floatValue())),
                point.time,
                true);
        at.setRange(0f, Float.MAX_VALUE);
        at.setWheel(0.05f);
        at.setTips(Component.translatable("es.sequence.point.time.tips"));
        group.addConfigurator(at);
        if (row.type.windows()) {
            NumberConfigurator length = new NumberConfigurator(
                    "es.sequence.point.duration",
                    () -> point.duration,
                    value -> edit(
                            ctx, "es.sequence.edit.resize", () -> resizePoint(document, point, value.floatValue())),
                    point.duration,
                    true);
            length.setRange(row.type.minDuration(), Float.MAX_VALUE);
            length.setWheel(0.05f);
            length.setTips(Component.translatable("es.sequence.point.duration.tips"));
            if (row.type == SequenceRowTypes.ANIMATION) {
                Button fit = fitToAnimation(ctx, document, row, point);
                length.addInlineChild(fit);
                // on the row, not the button: a button greyed out is not ticked, and would never come back
                SequenceAnimationLength.Memo animation = new SequenceAnimationLength.Memo();
                length.addEventListener(
                        UIEvents.TICK, e -> fit.setActive(ctx.writable() && !Float.isNaN(animation.lengthOf(point))));
            }
            group.addConfigurator(length);
        }
        SequenceFields.add(
                group,
                row.type.details(),
                point.values,
                document,
                document.slotOf(row),
                change -> {
                    if (row.type == SequenceRowTypes.ANIMATION) {
                        // one step with the length it brings: a section fitted to its animation stays fitted
                        edit(ctx, "es.sequence.edit.value", () -> {
                            SequenceAnimationLength.Before before = SequenceAnimationLength.before(point);
                            change.run();
                            if (SequenceAnimationLength.follow(point, before, row.type.minDuration())) {
                                document.touch();
                            }
                        });
                    } else {
                        edit(ctx, "es.sequence.edit.value", change);
                    }
                    if (row.type == SequenceRowTypes.FX) {
                        // an effect section's drives have rows of their own under the effects row
                        ctx.requestRebuild();
                    }
                },
                (before, after) -> {
                    if (ctx.writable()) {
                        ctx.pushApplied(
                                "es.sequence.edit.value",
                                () -> SequenceSettingsRowEditor.restore(ctx, document, after),
                                () -> SequenceSettingsRowEditor.restore(ctx, document, before));
                        ctx.refreshPreview();
                    }
                },
                (source, change) -> editMerged(ctx, "es.sequence.edit.value", source, change));
    }

    /** Sets an animation section's length to play its animation once through, as one step of History. */
    private Button fitToAnimation(ClipTimelineContext ctx, SequenceDocument document, Row row, Point point) {
        Button fit = new Button();
        fit.setText("es.sequence.point.fit_animation")
                .setOnClick(e -> edit(ctx, "es.sequence.edit.fit_animation", () -> {
                    float length = SequenceAnimationLength.fitted(point);
                    if (!Float.isNaN(length) && SequenceAnimationLength.fit(point, length, row.type.minDuration())) {
                        document.touch();
                    }
                }))
                .setId("es_sequence_fit_animation");
        fit.style(style -> style.tooltips(Component.translatable("es.sequence.point.fit_animation.tips")));
        return fit;
    }

    /**
     * As {@link #edit}, one step of History with the step before it when that came from the same {@code source}: a
     * control that reports every mouse move of a drag makes one step of the drag.
     */
    private void editMerged(ClipTimelineContext ctx, String key, Object source, Runnable mutation) {
        if (!ctx.writable()) {
            return;
        }
        SequenceDocument document = SequenceEditorState.documentOf(ctx);
        Object before = snapshot(document);
        int version = document.version();
        mutation.run();
        if (document.version() == version) {
            return;
        }
        Object after = snapshot(document);
        ctx.pushApplied(key, source, () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
        ctx.refreshPreview();
    }

    @Override
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return SequenceSettingsRowEditor.settingsOf(ctx, track, change -> {
            edit(ctx, "es.sequence.edit.setting", change);
            // the row's label is made of its settings (the component and property it keys)
            ctx.requestRebuild();
        });
    }

    @Override
    protected void extendLaneMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        SequenceSettingsRowEditor.rowMenu(
                menu, ctx, track, change -> edit(ctx, "es.sequence.edit.remove_track", change));
    }

    @Override
    protected String laneId() {
        return "lane";
    }

    @Override
    protected String headerId() {
        return "header";
    }

    @Override
    protected String addKey() {
        return "es.sequence.edit.add";
    }

    @Override
    protected String removeKey() {
        return "es.sequence.edit.remove";
    }

    @Override
    protected String moveKey() {
        return "es.sequence.edit.move";
    }

    @Override
    protected String resizeKey() {
        return "es.sequence.edit.resize";
    }

    @Override
    protected String menuAddKey() {
        return "es.sequence.menu.add";
    }

    @Override
    protected String atKey() {
        return "es.sequence.point.at";
    }

    @Override
    protected @Nullable CompoundTag extraOf(Point point) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("duration", point.duration);
        if (point.owner != null) {
            tag.putString("kind", point.owner.type.id());
        }
        CompoundTag values = new CompoundTag();
        point.values.forEach((key, value) -> {
            if (value instanceof Float number) {
                values.putFloat(key, number);
            } else if (value instanceof Integer number) {
                values.putInt(key, number);
            } else if (value instanceof Boolean flag) {
                values.putBoolean(key, flag);
            } else if (value instanceof String text) {
                values.putString(key, text);
            } else if (value instanceof Vector3f vector) {
                ListTag numbers = new ListTag();
                numbers.add(FloatTag.valueOf(vector.x));
                numbers.add(FloatTag.valueOf(vector.y));
                numbers.add(FloatTag.valueOf(vector.z));
                values.put(key, numbers);
            } else if (value instanceof ShakeValue shake) {
                shake.write(values, key);
            } else if (value instanceof CompoundTag data) {
                values.put(key, data.copy());
            }
        });
        if (!SequenceRowTypes.drivesOf(point).isEmpty()) {
            values.put(SequenceRowTypes.DRIVES, FxDrive.saveAll(SequenceRowTypes.drivesOf(point)));
        }
        tag.put("values", values);
        return tag;
    }

    @Override
    protected void applyExtra(TimelineDocument document, Point point, @Nullable CompoundTag extra) {
        if (extra == null) {
            return;
        }
        // Only fields the target row has, read as that field's kind: a key from another kind of row brings only its
        // time. A section keeps a length whatever was copied: a key pasted onto a row of shots is a shot.
        float copied = extra.getFloat("duration");
        Row onto = point.owner;
        if (onto != null && onto.type.windows() && onto.type.minDuration() <= 0f && extra.contains("duration")) {
            // a row where zero length means something: a copied burst stays a burst
            point.duration = Math.max(0f, copied);
        } else {
            point.duration = point.duration > 0f ? Math.max(minDuration(), copied > 0f ? copied : point.duration) : 0f;
        }
        CompoundTag values = extra.getCompound("values");
        // a control's channels are numbered, not named: another kind of control's numbers mean other things
        boolean otherControl = onto != null
                && onto.type instanceof SequenceRowTypes.RigControlRow
                && !onto.type.id().equals(extra.getString("kind"));
        for (String key : List.copyOf(point.values.keySet())) {
            if (!values.contains(key) || (otherControl && !key.equals(SequenceRowTypes.SHAPE))) {
                continue;
            }
            Object had = point.values.get(key);
            if (had instanceof Float) {
                point.values.put(key, values.getFloat(key));
            } else if (had instanceof Integer) {
                point.values.put(key, values.getInt(key));
            } else if (had instanceof Boolean) {
                point.values.put(key, values.getBoolean(key));
            } else if (had instanceof String) {
                point.values.put(key, values.getString(key));
            } else if (had instanceof Vector3f) {
                ListTag numbers = values.getList(key, Tag.TAG_FLOAT);
                if (numbers.size() == 3) {
                    point.values.put(key, new Vector3f(numbers.getFloat(0), numbers.getFloat(1), numbers.getFloat(2)));
                }
            } else if (had instanceof ShakeValue) {
                point.values.put(key, ShakeValue.read(values, key));
            } else if (had instanceof CompoundTag) {
                point.values.put(key, values.getCompound(key).copy());
            } else if (key.equals(SequenceRowTypes.DRIVES)) {
                // read again rather than shared: a colour among them is changed in place by its control
                point.values.put(key, List.copyOf(FxDrive.loadAll(values.getList(key, Tag.TAG_COMPOUND))));
            }
        }
        ((SequenceDocument) document).touch();
    }

    @Override
    protected void relabel(TimelineDocument document, Point point, String label) {
        // a point has no name of its own to put back
    }
}
