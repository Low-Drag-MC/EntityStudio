package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The Notifies lane — Unreal's <i>named</i> notify, the kind that reaches the Animation Blueprint:
 * a notify with no {@code UAnimNotify} object is identified purely by its name, and the runtime
 * calls {@code AnimNotify_<Name>} on the AnimInstance ({@code AnimInstance.cpp:2071-2074}).
 * {@link ClipDocument.Notify} is exactly that shape — a time, a name, structured args.
 *
 * <p>Everything about <i>being a lane of draggable points</i> is {@link PointLaneEditor}. What is
 * here is what makes a notify a notify: it carries arguments, and it lights up as the preview
 * crosses it — because a notify <b>fires</b>, which is the entire difference from a sync marker.
 */
public class NotifyTrackEditor extends PointLaneEditor<ClipDocument.Notify> {

    public static final NotifyTrackEditor INSTANCE = new NotifyTrackEditor();

    private static final int MARKER = 0xFF50C878;
    private static final int MARKER_FIRING = 0xFFFFE066;

    private NotifyTrackEditor() {
    }

    @Override
    protected List<ClipDocument.Notify> points(ClipTimelineContext ctx) {
        return ctx.state().document.notifies();
    }

    @Override
    protected float timeOf(ClipDocument.Notify point) {
        return point.time();
    }

    @Override
    protected String labelOf(ClipDocument.Notify point) {
        return point.id();
    }

    @Override
    protected ClipDocument.Notify addPoint(ClipDocument document, float time) {
        return document.addNotify(time, "event", null);
    }

    @Override
    protected void movePoint(ClipDocument document, ClipDocument.Notify point, float time) {
        document.moveNotify(point, time);
    }

    @Override
    protected void removePoint(ClipDocument document, ClipDocument.Notify point) {
        document.removeNotify(point);
    }

    /** ⚠️ The firing highlight is the one piece of drawing a marker has no equivalent of. */
    @Override
    protected int pointColour(ClipTimelineContext ctx, ClipDocument.Notify point) {
        return ctx.state().isNotifyFiring(point) ? MARKER_FIRING : MARKER;
    }

    @Override
    protected String laneId() {
        return "es_clip_lane_notify";
    }

    @Override
    protected String headerId() {
        return "es_clip_notify_header";
    }

    @Override
    protected String addKey() {
        return "es.clip.edit.add_notify";
    }

    @Override
    protected String removeKey() {
        return "es.clip.edit.remove_notify";
    }

    @Override
    protected String moveKey() {
        return "es.clip.edit.move_notify";
    }

    @Override
    protected String menuAddKey() {
        return "es.clip.menu.add_notify";
    }

    @Override
    protected String atKey() {
        return "es.clip.notify.at";
    }

    @Override
    protected void inspectOne(ClipTimelineContext ctx, ClipTrack track, ClipDocument.Notify notify,
                              ConfiguratorGroup group) {
        ClipDocument document = ctx.state().document;
        boolean readOnly = !ctx.writable();
        group.addConfigurator(new StringConfigurator("es.clip.notify.id",
                notify::id, value -> {
                    document.setNotifyId(notify, value);
                    ctx.refreshPreview();
                }, notify.id(), readOnly));
        // ⚠️ A tag field, not a text field. A notify's arguments are a CompoundTag — see ClipEvent —
        // so the author edits NBT here and the Event Graph reads it with KilaGraph's mc/nbt nodes,
        // rather than both ends inventing a way to parse one string.
        var args = new com.lowdragmc.lowdraglib2.configurator.ui.TagConfigurator(
                "es.clip.notify.args", notify::args,
                value -> document.setNotifyArgs(notify,
                        value instanceof CompoundTag compound ? compound : new CompoundTag()),
                new CompoundTag(), false);
        args.setTips(Component.translatable("es.clip.notify.args.tips"));
        args.tagField.setCompoundTagOnly();
        args.tagField.setActive(!readOnly);
        group.addConfigurator(args);
        NumberConfigurator at = new NumberConfigurator("es.clip.notify.time",
                notify::time, value -> {
                    document.moveNotify(notify, value.floatValue());
                    ctx.refreshPreview();
                }, notify.time(), readOnly);
        at.setRange(0f, Float.MAX_VALUE);
        group.addConfigurator(at);
    }

    @Override
    protected void relabel(ClipDocument document, ClipDocument.Notify point, String label) {
        document.setNotifyId(point, label);
    }

    /** A notify's arguments travel with it — a copied footstep that lost its surface is not one. */
    @Override
    protected CompoundTag extraOf(ClipDocument.Notify point) {
        return point.args().copy();
    }

    @Override
    protected void applyExtra(ClipDocument document, ClipDocument.Notify point, CompoundTag extra) {
        document.setNotifyArgs(point, extra);
    }

    // ---- undo snapshot -------------------------------------------------------------------------

    /**
     * The whole notify list, restored wholesale.
     *
     * <p>Snapshot/restore rather than per-notify inverse operations — Photon's shape, and it
     * sidesteps the object-identity trap the previous version fell into: an undo that re-created a
     * notify left every other history entry pointing at an object the document no longer held.
     */
    private record NotifySnapshot(List<float[]> times, List<String> ids, List<CompoundTag> args) {
    }

    @Override
    protected Object snapshot(ClipDocument document) {
        List<float[]> times = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        List<CompoundTag> args = new ArrayList<>();
        for (ClipDocument.Notify notify : document.notifies()) {
            times.add(new float[]{notify.time()});
            ids.add(notify.id());
            // ⚠️ copied: the snapshot is what an undo restores, and a live reference to the very
            // compound the author is editing would restore whatever it had become
            args.add(notify.args().copy());
        }
        return new NotifySnapshot(times, ids, args);
    }

    @Override
    protected void restore(ClipDocument document, Object snapshot) {
        NotifySnapshot s = (NotifySnapshot) snapshot;
        document.replaceNotifies(s.times(), s.ids(), s.args());
    }

    @Override
    protected boolean sameTimes(Object a, Object b) {
        List<float[]> x = ((NotifySnapshot) a).times();
        List<float[]> y = ((NotifySnapshot) b).times();
        if (x.size() != y.size()) {
            return false;
        }
        for (int i = 0; i < x.size(); i++) {
            if (x.get(i)[0] != y.get(i)[0]) {
                return false;
            }
        }
        return true;
    }

    // ---- compatibility -------------------------------------------------------------------------

    /** The group header's add button, and the name the scenarios call it by. */
    public void addNotify(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, float time) {
        addAt(ctx, track, state, time);
    }

    /** @see PointLaneEditor#selectionOf */
    public static Set<ClipDocument.Notify> selectionOf(ClipTrackUIState state) {
        return PointLaneEditor.selectionOf(state);
    }
}
