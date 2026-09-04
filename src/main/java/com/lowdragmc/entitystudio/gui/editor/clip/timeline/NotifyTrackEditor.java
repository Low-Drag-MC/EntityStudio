package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The Notifies lanes — Unreal's notify panel, one {@link NotifyTrack} per lane.
 *
 * <p>A notify here is a {@link ClipDocument.Notify}: a point or a window on a lane, named, with
 * structured arguments and optionally a handler of its own kind. Everything about <i>being a lane
 * of draggable points and bars</i> is {@link PointLaneEditor}. What is here is what makes a notify
 * a notify: which lane it is on, how long its window is, what handles it, and that it lights up as
 * the preview crosses it — because a notify <b>fires</b>, which is the entire difference from a
 * sync marker.
 */
public class NotifyTrackEditor extends PointLaneEditor<ClipDocument.Notify> {

    public static final NotifyTrackEditor INSTANCE = new NotifyTrackEditor();

    private static final int MARKER = 0xFF50C878;
    private static final int MARKER_FIRING = 0xFFFFE066;
    /** The kind-menu entry for a notify with no handler — the Animation Blueprint gets it by name. */
    private static final String NAMED = "named";

    private NotifyTrackEditor() {
    }

    // ---- the lane ------------------------------------------------------------------------------

    /** This lane's notifies only: the document holds them all, the lane is a filter over it. */
    @Override
    protected List<ClipDocument.Notify> points(ClipTimelineContext ctx, ClipTrack track) {
        int lane = laneOf(track);
        List<ClipDocument.Notify> all = lanes(ctx).notifies();
        List<ClipDocument.Notify> mine = new ArrayList<>(all.size());
        for (ClipDocument.Notify notify : all) {
            if (notify.track() == lane) {
                mine.add(notify);
            }
        }
        return mine;
    }

    /** The document as notify lanes — the one thing this editor needs of it, on either timeline. */
    private static NotifyLanes lanes(ClipTimelineContext ctx) {
        return (NotifyLanes) ctx.state().timelineDocument();
    }

    private static int laneOf(ClipTrack track) {
        return track instanceof NotifyTrack lane ? lane.laneIndex() : 0;
    }

    @Override
    protected float timeOf(ClipDocument.Notify point) {
        return point.time();
    }

    @Override
    protected float durationOf(ClipDocument.Notify point) {
        return point.duration();
    }

    @Override
    protected String labelOf(ClipDocument.Notify point) {
        return point.name();
    }

    @Override
    protected ClipDocument.Notify addPoint(TimelineDocument document, ClipTrack track, float time) {
        NotifyLanes lanes = (NotifyLanes) document;
        return lanes.addNotify(time, "event", null, laneOf(track));
    }

    @Override
    protected void movePoint(TimelineDocument document, ClipDocument.Notify point, float time) {
        NotifyLanes lanes = (NotifyLanes) document;
        lanes.moveNotify(point, time);
    }

    @Override
    protected void resizePoint(TimelineDocument document, ClipDocument.Notify point, float duration) {
        NotifyLanes lanes = (NotifyLanes) document;
        lanes.setNotifyDuration(point, duration);
    }

    @Override
    protected void removePoint(TimelineDocument document, ClipDocument.Notify point) {
        NotifyLanes lanes = (NotifyLanes) document;
        lanes.removeNotify(point);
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
    protected String resizeKey() {
        return "es.clip.edit.resize_notify";
    }

    @Override
    protected String menuAddKey() {
        return "es.clip.menu.add_notify";
    }

    @Override
    protected String atKey() {
        return "es.clip.notify.at";
    }

    /** Lane management, on the lane's own menu — Unreal's "Add Notify Track" / "Remove Notify Track". */
    @Override
    protected void extendLaneMenu(TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track,
                                  ClipTrackUIState state) {
        NotifyLanes document = lanes(ctx);
        menu.leaf("es.clip.menu.add_notify_track", () -> {
            Object before = snapshot(document);
            document.addNotifyLane();
            Object after = snapshot(document);
            ctx.pushApplied("es.clip.edit.add_notify_track", () -> restore(document, after),
                    () -> restore(document, before));
            ctx.requestRebuild();
        });
        int lane = laneOf(track);
        boolean empty = points(ctx, track).isEmpty();
        if (empty && document.notifyLaneCount() > 1) {
            menu.leaf("es.clip.menu.remove_notify_track", () -> {
                Object before = snapshot(document);
                if (document.removeNotifyLane(lane)) {
                    Object after = snapshot(document);
                    ctx.pushApplied("es.clip.edit.remove_notify_track", () -> restore(document, after),
                            () -> restore(document, before));
                    ctx.requestRebuild();
                }
            });
        }
    }

    // ---- details -------------------------------------------------------------------------------

    @Override
    protected void inspectOne(ClipTimelineContext ctx, ClipTrack track, ClipDocument.Notify notify,
                              ConfiguratorGroup group) {
        NotifyLanes document = lanes(ctx);
        boolean readOnly = !ctx.writable();
        // ⚠️ The 5th argument is forceUpdate, NOT read-only — see MontageBasicSettingsPanel. The
        // setter is gated instead, or a read-only clip takes every edit and only Save refuses.
        group.addConfigurator(new StringConfigurator("es.clip.notify.name",
                notify::name, value -> {
                    if (readOnly) {
                        return;
                    }
                    document.setNotifyName(notify, value);
                    ctx.refreshPreview();
                }, notify.name(), false));
        // the rest through edit(): read-only refused there, one history entry per change
        NumberConfigurator at = new NumberConfigurator("es.clip.notify.time",
                notify::time, value -> edit(ctx, "es.clip.edit.notify",
                        () -> document.moveNotify(notify, value.floatValue())),
                notify.time(), false);
        at.setRange(0f, Float.MAX_VALUE);
        group.addConfigurator(at);
        // zero is a point; anything above turns it into a window. The same row, because Unreal's
        // panel shows the same "Duration" for both and an author turns one into the other by typing
        NumberConfigurator duration = new NumberConfigurator("es.clip.notify.duration",
                notify::duration, value -> edit(ctx, "es.clip.edit.notify",
                        () -> document.setNotifyDuration(notify, value.floatValue())),
                notify.duration(), false);
        duration.setRange(0f, Float.MAX_VALUE);
        group.addConfigurator(duration);
        NumberConfigurator lane = new NumberConfigurator("es.clip.notify.track",
                notify::track, value -> {
                    edit(ctx, "es.clip.edit.notify", () -> document.setNotifyTrack(notify, value.intValue()));
                    ctx.requestRebuild();   // it moved lanes, and lanes are rows
                }, notify.track(), false);
        lane.setRange(0, 63);
        group.addConfigurator(lane);
        group.addConfigurator(handlerRow(ctx, document, notify, readOnly));
        // ⚠️ A tag field, not a text field. A notify's arguments are a CompoundTag — see NotifyEvent —
        // so the author edits NBT here and whoever handles it reads a compound rather than parsing
        // one line of text.
        var args = new com.lowdragmc.lowdraglib2.configurator.ui.TagConfigurator(
                "es.clip.notify.args", notify::args,
                value -> edit(ctx, "es.clip.edit.notify", () -> document.setNotifyArgs(notify,
                        value instanceof CompoundTag compound ? compound : new CompoundTag())),
                new CompoundTag(), false);
        args.setTips(Component.translatable("es.clip.notify.args.tips"));
        args.tagField.setCompoundTagOnly();
        args.tagField.setActive(!readOnly);
        group.addConfigurator(args);
        group.addConfigurator(advancedRows(ctx, document, notify));
    }

    /**
     * Which kind handles this notify — "named" for none, else a registered
     * {@link NotifyHandlerType} — with that kind's own rows beneath.
     *
     * <p>{@link ConfiguratorSelectorConfigurator} is LDLib2's answer to a polymorphic value with
     * per-kind fields, the same shape the input triggers use ({@code InputChains.row}). The kind's
     * rows come from {@link ConfiguratorParser}, so a third-party handler needs no code here.
     *
     * <p>⚠️ A handler's own rows edit the handler in place and the document would never hear of it;
     * the rows' change event is what tells it — one history entry per change, snapshot to snapshot,
     * like every other notify edit.
     */
    private Configurator handlerRow(ClipTimelineContext ctx, NotifyLanes document,
                                    ClipDocument.Notify notify, boolean readOnly) {
        List<String> kinds = new ArrayList<>();
        kinds.add(NAMED);
        kinds.addAll(NotifyHandlers.ids());
        var row = new ConfiguratorSelectorConfigurator<>("es.clip.notify.handler",
                () -> notify.handler() == null ? NAMED : notify.handler().type().id(),
                chosen -> {
                    if (readOnly) {
                        return;
                    }
                    NotifyHandlerType<?> type = NAMED.equals(chosen) ? null : NotifyHandlers.byId(chosen);
                    NotifyHandler made = type == null ? null : type.create();
                    Object before = snapshot(document);
                    document.setNotifyHandler(notify, made);
                    Object after = snapshot(document);
                    ctx.pushApplied("es.clip.edit.notify_handler", () -> restore(document, after),
                            () -> restore(document, before));
                    ctx.refreshPreview();
                },
                NAMED, true, kinds,
                id -> NAMED.equals(id) ? Component.translatable("es.clip.notify.handler.named").getString() : id,
                (chosen, rows) -> {
                    NotifyHandler handler = notify.handler();
                    if (handler == null) {
                        return;
                    }
                    ConfiguratorParser.createConfigurators(rows, handler);
                    Object[] last = {snapshot(document)};
                    rows.addEventListener(Configurator.CHANGE_EVENT, event -> {
                        if (readOnly) {
                            return;
                        }
                        document.notifyHandlerEdited(notify);
                        Object after = snapshot(document);
                        Object before = last[0];
                        last[0] = after;
                        ctx.pushApplied("es.clip.edit.notify_handler", () -> restore(document, after),
                                () -> restore(document, before));
                        ctx.refreshPreview();
                    });
                });
        row.setTips(Component.translatable("es.clip.notify.handler.tips"));
        return row;
    }

    /** The switches Unreal folds away under a notify's details: when it fires, and where. */
    private Configurator advancedRows(ClipTimelineContext ctx, NotifyLanes document, ClipDocument.Notify notify) {
        ConfiguratorGroup advanced = new ConfiguratorGroup("es.clip.notify.advanced", true);
        NumberConfigurator threshold = new NumberConfigurator("es.clip.notify.weight_threshold",
                notify::triggerWeightThreshold,
                value -> edit(ctx, "es.clip.edit.notify",
                        () -> document.setNotifyWeightThreshold(notify, value.floatValue())),
                NotifyEvent.DEFAULT_WEIGHT_THRESHOLD, false);
        threshold.setRange(0f, 1f);
        threshold.setTips(Component.translatable("es.clip.notify.weight_threshold.tips"));
        advanced.addConfigurator(threshold);
        NumberConfigurator chance = new NumberConfigurator("es.clip.notify.chance",
                notify::triggerChance, value -> edit(ctx, "es.clip.edit.notify",
                        () -> document.setNotifyChance(notify, value.floatValue())),
                1f, false);
        chance.setRange(0f, 1f);
        chance.setTips(Component.translatable("es.clip.notify.chance.tips"));
        advanced.addConfigurator(chance);
        var dedicated = new BooleanConfigurator("es.clip.notify.dedicated_server",
                notify::triggerOnDedicatedServer,
                value -> edit(ctx, "es.clip.edit.notify", () -> document.setNotifyDedicatedServer(notify, value)),
                true, false);
        dedicated.setTips(Component.translatable("es.clip.notify.dedicated_server.tips"));
        advanced.addConfigurator(dedicated);
        var follower = new BooleanConfigurator("es.clip.notify.follower",
                notify::triggerOnFollower,
                value -> edit(ctx, "es.clip.edit.notify", () -> document.setNotifyFollower(notify, value)),
                false, false);
        follower.setTips(Component.translatable("es.clip.notify.follower.tips"));
        advanced.addConfigurator(follower);
        return advanced;
    }

    @Override
    protected void relabel(TimelineDocument document, ClipDocument.Notify point, String label) {
        NotifyLanes lanes = (NotifyLanes) document;
        lanes.setNotifyName(point, label);
    }

    /** Everything but name and time travels with a copied notify — a copied window is a window. */
    @Override
    protected CompoundTag extraOf(ClipDocument.Notify point) {
        return com.lowdragmc.entitystudio.runtime.asset.NotifyCodec.write(point.toEvent(Float.MAX_VALUE));
    }

    @Override
    protected void applyExtra(TimelineDocument document, ClipDocument.Notify point, @Nullable CompoundTag extra) {
        NotifyLanes lanes = (NotifyLanes) document;
        if (extra == null) {
            return;
        }
        NotifyEvent copied = com.lowdragmc.entitystudio.runtime.asset.NotifyCodec.read(extra);
        lanes.setNotifyDuration(point, copied.duration());
        lanes.setNotifyArgs(point, copied.argsView());
        lanes.setNotifyHandler(point, copied.handler());
        lanes.setNotifyWeightThreshold(point, copied.triggerWeightThreshold());
        lanes.setNotifyChance(point, copied.triggerChance());
        lanes.setNotifyDedicatedServer(point, copied.triggerOnDedicatedServer());
        lanes.setNotifyFollower(point, copied.triggerOnFollower());
        lanes.setNotifyTickType(point, copied.tickType());
    }

    // ---- undo snapshot -------------------------------------------------------------------------

    /**
     * The whole notify list plus the lane count, restored wholesale.
     *
     * <p>Snapshot/restore rather than per-notify inverse operations — Photon's shape, and it
     * sidesteps the object-identity trap the previous version fell into: an undo that re-created a
     * notify left every other history entry pointing at an object the document no longer held.
     */
    private record NotifySnapshot(List<ClipDocument.Notify> notifies, int lanes) {
    }

    @Override
    protected Object snapshot(TimelineDocument document) {
        NotifyLanes lanes = (NotifyLanes) document;
        List<ClipDocument.Notify> copies = new ArrayList<>();
        for (ClipDocument.Notify notify : lanes.notifies()) {
            // ⚠️ copied: the snapshot is what an undo restores, and a live reference to the very
            // object the author is editing would restore whatever it had become
            copies.add(notify.copy());
        }
        return new NotifySnapshot(copies, lanes.notifyLaneCount());
    }

    @Override
    protected void restore(TimelineDocument document, Object snapshot) {
        NotifyLanes lanes = (NotifyLanes) document;
        NotifySnapshot s = (NotifySnapshot) snapshot;
        lanes.replaceNotifies(s.notifies(), s.lanes());
    }

    /** Times <b>and</b> durations: a resize that changed no start is still a change. */
    @Override
    protected boolean sameTimes(Object a, Object b) {
        List<ClipDocument.Notify> x = ((NotifySnapshot) a).notifies();
        List<ClipDocument.Notify> y = ((NotifySnapshot) b).notifies();
        if (x.size() != y.size()) {
            return false;
        }
        for (int i = 0; i < x.size(); i++) {
            if (x.get(i).time() != y.get(i).time() || x.get(i).duration() != y.get(i).duration()) {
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
