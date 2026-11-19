package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTimelineContext;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackUIState;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.PointLaneEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineDocument;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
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
 * A row of a sequence that has something on it: keys, or stretches with a length (shots, animation sections, shakes).
 * All of the timeline's handling of them — picking, dragging, box select, copy and paste, undo — is
 * {@link PointLaneEditor}'s, as for a montage's sections and a clip's notifies; what a point of each kind of row
 * carries is the row's {@link SequenceRowType} to say.
 *
 * <p>One editor for every kind of row, where the clip editor has one a kind: the kinds differ in their fields, which
 * are described, and in nothing that has to be written.
 */
public final class SequenceRowEditor extends PointLaneEditor<Point> {

    public static final SequenceRowEditor INSTANCE = new SequenceRowEditor(false);

    /**
     * For a row of keys of numbers (a position, a property): the same in everything but that it starts shut, and
     * draws what its numbers do between the keys behind them. What is under it is its curves in full
     * ({@link SequenceCurveRowEditor}), a box an author opens for the row being worked on.
     */
    public static final SequenceRowEditor KEYED = new SequenceRowEditor(true);

    private final boolean keyed;

    private SequenceRowEditor(boolean keyed) {
        this.keyed = keyed;
    }

    /**
     * Either instance's rows: a selection across sections and keys is dragged and deleted as one. Told apart by
     * instance, a drag would move the rows of one and leave the other's where they were.
     */
    @Override
    protected boolean isSibling(ClipTrack row) {
        return row.editor() instanceof SequenceRowEditor;
    }

    /**
     * Open from the first, but for a row of keys of numbers: the only rows under any other are what an effects row's
     * sections animate, which appear as they are added in Details — under a row that started shut they would appear to
     * nobody.
     */
    @Override
    public PointUIState<Point> createState() {
        PointUIState<Point> state = super.createState();
        state.expanded = !keyed;
        return state;
    }

    /**
     * Behind a row of keys of numbers, faintly, what the numbers do between the keys: the row's curves as the row
     * under it draws them shut. Where the keys are is what the lane is scanned for; what happens between them is what
     * a row of bare keys cannot say.
     */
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

    /** The row a point is on, for the calls that are handed the point and no track. */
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

    /** The row's name behind the mark of its kind. */
    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        UIElement header = super.buildHeaderContent(ctx, track, state);
        SequenceSettingsRowEditor.marked(header, rowOf(track));
        return header;
    }

    @Override
    protected Point addPoint(TimelineDocument document, ClipTrack track, float time) {
        Row row = rowOf(track);
        Point point = row.type.newPoint(row, time);
        // the first key of one of a post effect's numbers starts from what the effect itself has the number at: a
        // key at nothing would be a change nobody asked for
        Float own = row.points.isEmpty() ? SequencePostEffects.ownValue((SequenceDocument) document, row) : null;
        if (own != null) {
            point.values.put("value", own);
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

    // ---- undo: the whole sequence, as it is saved ----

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
    }

    @Override
    protected boolean sameTimes(Object a, Object b) {
        return sameFloats(((Snapshot) a).times(), ((Snapshot) b).times());
    }

    // ---- details ----

    @Override
    protected void inspectOne(ClipTimelineContext ctx, ClipTrack track, Point point, ConfiguratorGroup group) {
        inspect(ctx, rowOf(track), point, group);
    }

    /**
     * The Details rows of {@code point} of {@code row}: for the point picked on its lane, and for the same point
     * picked as a key of the row's curves ({@link SequenceCurveRowEditor}).
     */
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
            group.addConfigurator(length);
        }
        SequenceFields.add(
                group,
                row.type.values(),
                point.values,
                document,
                document.slotOf(row),
                change -> {
                    edit(ctx, "es.sequence.edit.value", change);
                    if (row.type == SequenceRowTypes.FX) {
                        // what an effect section animates has rows of its own under the effects row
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
                });
    }

    /** The row itself selected: what is said once for all of it. */
    @Override
    @Nullable
    public IConfigurable trackConfigurator(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        return SequenceSettingsRowEditor.settingsOf(ctx, track, change -> {
            edit(ctx, "es.sequence.edit.setting", change);
            // what the row is called is made of its settings (the component and property it keys)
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

    // ---- copy and paste: a point is its values ----

    @Override
    protected @Nullable CompoundTag extraOf(Point point) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("duration", point.duration);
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
        // only what the row it lands on has a field for, and only as that field's kind: a key copied from another
        // kind of row brings its time and nothing else
        // a stretch keeps a length whatever was copied: a key pasted onto a row of shots is a shot
        float copied = extra.getFloat("duration");
        Row onto = point.owner;
        if (onto != null && onto.type.windows() && onto.type.minDuration() <= 0f && extra.contains("duration")) {
            // a row where no length means something: a burst copied is a burst
            point.duration = Math.max(0f, copied);
        } else {
            point.duration = point.duration > 0f ? Math.max(minDuration(), copied > 0f ? copied : point.duration) : 0f;
        }
        CompoundTag values = extra.getCompound("values");
        for (String key : List.copyOf(point.values.keySet())) {
            if (!values.contains(key)) {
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
