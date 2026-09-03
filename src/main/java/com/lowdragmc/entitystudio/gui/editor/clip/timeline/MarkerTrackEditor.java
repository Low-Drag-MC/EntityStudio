package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The Sync Markers lane — Unreal's {@code FAnimSyncMarker}.
 *
 * <p>The same widget as the Notifies lane above it ({@link PointLaneEditor}) and a different
 * meaning: <b>nothing happens when the playhead crosses one of these</b>. A marker is a landmark
 * that other clips navigate by, so that a walk and a run put their feet down together instead of
 * merely reaching the same fraction of their own loops. See
 * {@link com.lowdragmc.entitystudio.core.animgraph.MarkerSync}.
 *
 * <p>Which is why there is no firing highlight and no arguments here: a marker has nothing to fire
 * and nothing to say. It has a name, and the name is the whole of its meaning — the follower is
 * looking for a marker called exactly that.
 */
public class MarkerTrackEditor extends PointLaneEditor<ClipDocument.Marker> {

    public static final MarkerTrackEditor INSTANCE = new MarkerTrackEditor();

    /** Blue rather than the notify lane's green, so the two lanes are not the same picture. */
    private static final int MARKER = 0xFF5AA9E6;

    private MarkerTrackEditor() {
    }

    @Override
    protected List<ClipDocument.Marker> points(ClipTimelineContext ctx, ClipTrack track) {
        return ClipTimelineContext.clipDocument(ctx).markers();
    }

    @Override
    protected float timeOf(ClipDocument.Marker point) {
        return point.time();
    }

    @Override
    protected String labelOf(ClipDocument.Marker point) {
        return point.name();
    }

    @Override
    protected ClipDocument.Marker addPoint(TimelineDocument timelineDocument, ClipTrack track, float time) {
        ClipDocument document = (ClipDocument) timelineDocument;
        return document.addMarker(time, "Marker");
    }

    @Override
    protected void movePoint(TimelineDocument timelineDocument, ClipDocument.Marker point, float time) {
        ClipDocument document = (ClipDocument) timelineDocument;
        document.moveMarker(point, time);
    }

    @Override
    protected void removePoint(TimelineDocument timelineDocument, ClipDocument.Marker point) {
        ClipDocument document = (ClipDocument) timelineDocument;
        document.removeMarker(point);
    }

    @Override
    protected int pointColour(ClipTimelineContext ctx, ClipDocument.Marker point) {
        return MARKER;
    }

    @Override
    protected String laneId() {
        return "es_clip_lane_sync_marker";
    }

    @Override
    protected String headerId() {
        return "es_clip_sync_marker_header";
    }

    @Override
    protected String addKey() {
        return "es.clip.edit.add_marker";
    }

    @Override
    protected String removeKey() {
        return "es.clip.edit.remove_marker";
    }

    @Override
    protected String moveKey() {
        return "es.clip.edit.move_marker";
    }

    @Override
    protected String menuAddKey() {
        return "es.clip.menu.add_marker";
    }

    @Override
    protected String atKey() {
        return "es.clip.marker.at";
    }

    @Override
    protected void inspectOne(ClipTimelineContext ctx, ClipTrack track, ClipDocument.Marker marker,
                              ConfiguratorGroup group) {
        ClipDocument document = ClipTimelineContext.clipDocument(ctx);
        boolean readOnly = !ctx.writable();
        StringConfigurator name = new StringConfigurator("es.clip.marker.name",
                marker::name, value -> {
                    document.setMarkerName(marker, value);
                    ctx.refreshPreview();
                }, marker.name(), readOnly);
        name.setTips(Component.translatable("es.clip.marker.name.tips"));
        group.addConfigurator(name);
        NumberConfigurator at = new NumberConfigurator("es.clip.marker.time",
                marker::time, value -> {
                    document.moveMarker(marker, value.floatValue());
                    ctx.refreshPreview();
                }, marker.time(), readOnly);
        at.setRange(0f, Float.MAX_VALUE);
        group.addConfigurator(at);
    }

    @Override
    protected void relabel(TimelineDocument timelineDocument, ClipDocument.Marker point, String label) {
        ClipDocument document = (ClipDocument) timelineDocument;
        document.setMarkerName(point, label);
    }

    // ---- undo snapshot -------------------------------------------------------------------------

    private record MarkerSnapshot(List<float[]> times, List<String> names) {
    }

    @Override
    protected Object snapshot(TimelineDocument timelineDocument) {
        ClipDocument document = (ClipDocument) timelineDocument;
        List<float[]> times = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (ClipDocument.Marker marker : document.markers()) {
            times.add(new float[]{marker.time()});
            names.add(marker.name());
        }
        return new MarkerSnapshot(times, names);
    }

    @Override
    protected void restore(TimelineDocument timelineDocument, Object snapshot) {
        ClipDocument document = (ClipDocument) timelineDocument;
        MarkerSnapshot s = (MarkerSnapshot) snapshot;
        document.replaceMarkers(s.times(), s.names());
    }

    @Override
    protected boolean sameTimes(Object a, Object b) {
        List<float[]> x = ((MarkerSnapshot) a).times();
        List<float[]> y = ((MarkerSnapshot) b).times();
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

    /** @see PointLaneEditor#selectionOf */
    public static Set<ClipDocument.Marker> selectionOf(ClipTrackUIState state) {
        return PointLaneEditor.selectionOf(state);
    }
}
