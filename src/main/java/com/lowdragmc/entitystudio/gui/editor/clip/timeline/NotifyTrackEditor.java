package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.Notify;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument.NotifyItem;
import com.lowdragmc.entitystudio.runtime.asset.NotifyCodec;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotify;
import com.lowdragmc.entitystudio.runtime.notify.NamedNotifyState;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The Notifies tracks — Persona's notify panel ({@code SAnimNotifyPanel.cpp}), one {@link NotifyLane}
 * per track.
 *
 * <p>A notify here is a {@link NotifyItem}: a typed {@link Notify} placed at a time on a track.
 * Everything about <i>being a lane of draggable points and bars</i> is {@link PointLaneEditor}.
 * What is here is what makes the notify lane the notify lane:
 *
 * <ul>
 *   <li><b>Add Notify... / Add Notify State...</b> on the lane's right-click, each listing the
 *       types that may sit on this document — a Montage Notify never appears in a clip editor,
 *       because its type says so ({@code NotifyType.canBePlaced}), exactly as Persona's class
 *       picker filters on {@code CanBePlaced} ({@code PersonaUtils.cpp:207});</li>
 *   <li>a track header that is <b>double-clicked into a text box</b> and right-clicked for Rename,
 *       Insert Track Above and Remove Track; the group's {@code +} adds a track
 *       ({@code AnimTimelineTrack_NotifiesPanel.cpp:88-158});</li>
 *   <li>Details drawn from the notify's own fields, with Persona's "Trigger Settings" folded
 *       away beneath them ({@code AnimNotifyDetails.cpp:419-435});</li>
 *   <li>a bar in the type's colour that lights as the preview crosses it — because a notify
 *       <b>fires</b>, which is the entire difference from a sync marker.</li>
 * </ul>
 */
public class NotifyTrackEditor extends PointLaneEditor<NotifyItem> {

    public static final NotifyTrackEditor INSTANCE = new NotifyTrackEditor();

    private static final int MARKER_FIRING = 0xFFFFE066;
    /** The name a "New Notify" starts with — the author retypes it in the Details or on the bar. */
    public static final String NEW_NAME = "Notify";
    /** Element id of the header's rename box, for the tests. */
    public static final String RENAME_FIELD_ID = "es_clip_notify_track_name";

    /** Persona starts a just-added track in rename mode; this is which one, per timeline. */
    private final WeakHashMap<ClipTimelineContext, Integer> pendingRename = new WeakHashMap<>();

    private NotifyTrackEditor() {}

    /** The lane's UI state plus its header, so a menu on the lane can start a rename on the header. */
    public static final class NotifyLaneState extends PointUIState<NotifyItem> {
        @Nullable
        UIElement headerRow;

        @Nullable
        Label headerLabel;

        boolean renaming;
    }

    /**
     * ⚠️ Open, so a notify's own keyed rows are visible without being hunted for. A lane's children
     * are an FX notify's property animations ({@link FxDriveTrack}) and nothing else, so a track
     * without them has no expander and this changes nothing — but a binding added in the Inspector
     * appearing on the timeline is the whole point of putting it there.
     */
    @Override
    public PointUIState<NotifyItem> createState() {
        NotifyLaneState state = new NotifyLaneState();
        state.expanded = true;
        return state;
    }

    // ---- the lane ------------------------------------------------------------------------------

    /** This track's notifies only: the document holds them all, the lane is a filter over it. */
    @Override
    protected List<NotifyItem> points(ClipTimelineContext ctx, ClipTrack track) {
        int lane = laneOf(track);
        List<NotifyItem> all = document(ctx).notifies();
        List<NotifyItem> mine = new ArrayList<>(all.size());
        for (NotifyItem notify : all) {
            if (notify.track() == lane) {
                mine.add(notify);
            }
        }
        return mine;
    }

    /** The document as notify tracks — the one thing this editor needs of it, on either timeline. */
    private static NotifyDocument document(ClipTimelineContext ctx) {
        return NotifyDocument.of(ctx);
    }

    private static int laneOf(ClipTrack track) {
        return track instanceof NotifyLane lane ? lane.index() : 0;
    }

    @Override
    protected float timeOf(NotifyItem point) {
        return point.time();
    }

    @Override
    protected float durationOf(NotifyItem point) {
        return point.duration();
    }

    @Override
    protected String labelOf(NotifyItem point) {
        return point.label();
    }

    /** The plain add — a named notify, Persona's "New Notify"; the menus add typed ones through {@link #addTyped}. */
    @Override
    protected NotifyItem addPoint(TimelineDocument document, ClipTrack track, float time) {
        return ((NotifyDocument) document).addNotify(time, laneOf(track), new NamedNotify(NEW_NAME));
    }

    @Override
    protected void movePoint(TimelineDocument document, NotifyItem point, float time) {
        ((NotifyDocument) document).moveNotify(point, time);
    }

    @Override
    protected void resizePoint(TimelineDocument document, NotifyItem point, float duration) {
        ((NotifyDocument) document).setNotifyDuration(point, duration);
    }

    /** A state never shrinks below a frame at 30 — the document clamps there too ({@code NotifyList.setDuration}). */
    @Override
    protected float minDuration() {
        return NotifyEvent.MIN_STATE_DURATION;
    }

    @Override
    protected void removePoint(TimelineDocument document, NotifyItem point) {
        ((NotifyDocument) document).removeNotify(point);
    }

    /** The notify's colour — the author's, else the type's ({@code NotifyColor}) — and the firing highlight over it. */
    @Override
    protected int pointColour(ClipTimelineContext ctx, NotifyItem point) {
        return ctx.state().isNotifyFiring(point) ? MARKER_FIRING : point.effectiveColor();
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

    // ---- menus ---------------------------------------------------------------------------------

    /**
     * Persona's two submenus in place of one "add" leaf: <b>Add Notify...</b> — New Notify, the
     * names already in use, then every instant type this document may carry — and
     * <b>Add Notify State...</b> with the same shape for windows. What is listed is decided by the
     * types themselves ({@code NotifyType.canBePlaced}), so an addon's type appears without a line
     * here and a montage-only one does not appear on a clip.
     */
    @Override
    protected void addMenuEntries(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, float at) {
        NotifyDocument document = document(ctx);
        NotifySource source = document.notifySource();
        Set<String> names = document.usedNotifyNames();
        menu.branch(Component.translatable("es.clip.menu.add_notify_submenu"), m -> {
            m.leaf(
                    Component.translatable("es.clip.menu.new_notify"),
                    () -> addTyped(ctx, track, state, at, new NamedNotify(NEW_NAME)));
            if (!names.isEmpty()) {
                m.crossLine();
                for (String name : names) {
                    m.leaf(Component.literal(name), () -> addTyped(ctx, track, state, at, new NamedNotify(name)));
                }
            }
            List<NotifyType<?>> types = typesFor(source, NotifyKind.INSTANT, NamedNotify.TYPE);
            if (!types.isEmpty()) {
                m.crossLine();
                for (NotifyType<?> type : types) {
                    m.leaf(
                            Component.translatable(type.langKey()),
                            () -> addTyped(ctx, track, state, at, type.create()));
                }
            }
        });
        menu.branch(Component.translatable("es.clip.menu.add_notify_state_submenu"), m -> {
            m.leaf(
                    Component.translatable("es.clip.menu.new_notify_state"),
                    () -> addTyped(ctx, track, state, at, new NamedNotifyState(NEW_NAME)));
            if (!names.isEmpty()) {
                m.crossLine();
                for (String name : names) {
                    m.leaf(Component.literal(name), () -> addTyped(ctx, track, state, at, new NamedNotifyState(name)));
                }
            }
            List<NotifyType<?>> types = typesFor(source, NotifyKind.STATE, NamedNotifyState.TYPE);
            if (!types.isEmpty()) {
                m.crossLine();
                for (NotifyType<?> type : types) {
                    m.leaf(
                            Component.translatable(type.langKey()),
                            () -> addTyped(ctx, track, state, at, type.create()));
                }
            }
        });
    }

    /** The registered types of one kind that may sit on {@code source}, minus the one the "New" entry stands for. */
    private static List<NotifyType<?>> typesFor(NotifySource source, NotifyKind kind, NotifyType<?> except) {
        List<NotifyType<?>> types = new ArrayList<>();
        for (NotifyType<?> type : NotifyTypes.placeable(source, kind)) {
            if (!type.equals(except)) {
                types.add(type);
            }
        }
        return types;
    }

    /** Places a notify of a given type at {@code at} on the lane, selects it and opens its Details — one history entry. */
    @SuppressWarnings("unchecked")
    public NotifyItem addTyped(
            ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, float at, Notify notify) {
        PointUIState<NotifyItem> st = (PointUIState<NotifyItem>) state;
        NotifyDocument document = document(ctx);
        Object before = snapshot(document);
        NotifyItem created = document.addNotify(Math.max(0f, at), laneOf(track), notify);
        Object after = snapshot(document);
        ctx.pushApplied(addKey(), () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
        ctx.selectItemIn(track);
        st.selected.clear();
        st.selected.add(created);
        st.explicitSelection = true;
        ctx.inspectProperty(track, IConfigurable.create(group -> inspectOne(ctx, track, created, group)));
        ctx.refreshPreview();
        ctx.requestRebuild(); // a new item is a new element
        return created;
    }

    /** On a notify: Delete, and Persona's "Replace with Notify..." / "Replace with Notify State...". */
    @Override
    protected void hitMenuEntries(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state, NotifyItem hit) {
        super.hitMenuEntries(menu, ctx, track, state, hit);
        NotifyDocument document = document(ctx);
        NotifySource source = document.notifySource();
        menu.branch(Component.translatable("es.clip.menu.replace_notify"), m -> {
            for (NotifyType<?> type : NotifyTypes.placeable(source, NotifyKind.INSTANT)) {
                m.leaf(Component.translatable(type.langKey()), () -> replaceWith(ctx, hit, type));
            }
        });
        menu.branch(Component.translatable("es.clip.menu.replace_notify_state"), m -> {
            for (NotifyType<?> type : NotifyTypes.placeable(source, NotifyKind.STATE)) {
                m.leaf(Component.translatable(type.langKey()), () -> replaceWith(ctx, hit, type));
            }
        });
    }

    /** Another type in the same place; a name carries over when both sides have one. */
    private void replaceWith(ClipTimelineContext ctx, NotifyItem item, NotifyType<?> type) {
        NotifyDocument document = document(ctx);
        Notify made = type.create();
        if (item.instance().canRelabel() && made.canRelabel()) {
            made.relabel(item.instance().label());
        }
        Object before = snapshot(document);
        document.replaceNotify(item, made);
        Object after = snapshot(document);
        ctx.pushApplied(
                "es.clip.edit.replace_notify",
                () -> undoRestore(ctx, document, after),
                () -> undoRestore(ctx, document, before));
        ctx.requestRebuild();
        ctx.refreshPreview();
    }

    /** Track management on the lane's own menu — Rename, Insert Track Above, Remove Track. */
    @Override
    protected void extendLaneMenu(
            TreeBuilder.Menu menu, ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        NotifyDocument document = document(ctx);
        int lane = laneOf(track);
        menu.crossLine();
        menu.leaf("es.clip.menu.rename_notify_track", () -> beginRename(ctx, track, state));
        menu.leaf(
                "es.clip.menu.insert_notify_track",
                () -> trackEdit(ctx, "es.clip.edit.insert_notify_track", () -> document.insertNotifyTrack(lane)));
        if (document.notifyTrackCount() > 1) {
            int occupants = points(ctx, track).size();
            Component label = occupants == 0
                    ? Component.translatable("es.clip.menu.remove_notify_track")
                    : Component.translatable("es.clip.menu.remove_notify_track_occupied", occupants);
            menu.leaf(
                    label,
                    () -> trackEdit(ctx, "es.clip.edit.remove_notify_track", () -> document.removeNotifyTrack(lane)));
        }
    }

    /** The group header's {@code +} — Persona's "Add Notify Track": a new track, opened for renaming. */
    public void addTrack(ClipTimelineContext ctx) {
        NotifyDocument document = document(ctx);
        Object before = snapshot(document);
        int index = document.addNotifyTrack();
        Object after = snapshot(document);
        ctx.pushApplied(
                "es.clip.edit.add_notify_track",
                () -> undoRestore(ctx, document, after),
                () -> undoRestore(ctx, document, before));
        pendingRename.put(ctx, index);
        ctx.requestRebuild();
    }

    /** One track operation as one history entry, with the rows rebuilt after it. */
    private void trackEdit(ClipTimelineContext ctx, String key, Runnable mutation) {
        NotifyDocument document = document(ctx);
        Object before = snapshot(document);
        mutation.run();
        Object after = snapshot(document);
        if (sameSnapshot(before, after)) {
            return;
        }
        ctx.pushApplied(key, () -> undoRestore(ctx, document, after), () -> undoRestore(ctx, document, before));
        ctx.clearInspection();
        ctx.requestRebuild();
    }

    // ---- the header: name, double-click to rename, right-click for the track menu ----------------

    @Override
    public UIElement buildHeaderContent(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        int lane = laneOf(track);
        UIElement row = new UIElement();
        row.setId(headerId() + "_" + lane);
        row.addClass("es-clip-track-notify");
        row.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
        });
        Label label = new Label();
        label.setValue(track.displayName());
        label.textStyle(style -> style.textColor(ColorPattern.WHITE.color));
        ClipTimelineContext.styleLabel(label);
        label.layout(l -> l.flex(1).heightPercent(100));
        row.addChild(label);
        if (state instanceof NotifyLaneState lane2) {
            lane2.headerRow = row;
            lane2.headerLabel = label;
            lane2.renaming = false;
        }
        if (ctx.writable()) {
            row.addEventListener(UIEvents.DOUBLE_CLICK, e -> {
                beginRename(ctx, track, state);
                e.stopPropagation();
            });
            row.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                if (e.button == 1) {
                    TreeBuilder.Menu menu = TreeBuilder.Menu.start();
                    extendLaneMenu(menu, ctx, track, state);
                    ctx.openMenu(e.x, e.y, menu);
                    e.stopPropagation();
                }
            });
            Integer pending = pendingRename.get(ctx);
            if (pending != null && pending == lane) {
                pendingRename.remove(ctx);
                beginRename(ctx, track, state);
            }
        }
        return row;
    }

    /**
     * Swaps the header's label for a text box — Persona's {@code SInlineEditableTextBlock}. The
     * document is written once, when the box closes (Enter, or focus leaving), so the history gets
     * <b>one</b> entry and nothing rebuilds the row under the author's cursor mid-word.
     *
     * <p>⚠️ Focus is asked for twice: now, and again when the row lands in the tree. A header built
     * during a rebuild is not attached yet, and {@code UIElement.focus()} on a detached element is a
     * no-op — which left a just-added track's box open but deaf, every keystroke going nowhere.
     */
    private void beginRename(ClipTimelineContext ctx, ClipTrack track, ClipTrackUIState state) {
        if (!ctx.writable()
                || !(state instanceof NotifyLaneState lane)
                || lane.headerRow == null
                || lane.headerLabel == null
                || lane.renaming) {
            return;
        }
        NotifyDocument document = document(ctx);
        int index = laneOf(track);
        UIElement row = lane.headerRow;
        Label label = lane.headerLabel;
        Object before = snapshot(document);
        String original = document.notifyTrackNames().get(index);
        lane.renaming = true;
        row.removeChild(label);
        TextField field = new TextField();
        field.setId(RENAME_FIELD_ID);
        field.setText(original, false);
        field.layout(l -> l.flex(1).heightPercent(100));
        boolean[] closed = {false};
        Runnable close = () -> {
            if (closed[0]) {
                return;
            }
            closed[0] = true;
            lane.renaming = false;
            String typed = field.getText();
            String name = typed == null || typed.trim().isEmpty() ? original : typed.trim();
            document.renameNotifyTrack(index, name);
            Object after = snapshot(document);
            if (!sameSnapshot(before, after)) {
                ctx.pushApplied(
                        "es.clip.edit.rename_notify_track",
                        () -> undoRestore(ctx, document, after),
                        () -> undoRestore(ctx, document, before));
            }
            ctx.requestRebuild();
        };
        field.addEventListener(UIEvents.BLUR, e -> close.run());
        field.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == 257 || e.keyCode == 335) { // Enter, keypad Enter
                close.run();
                e.stopPropagation();
            } else if (e.keyCode == 256) { // Escape: put the old name back
                field.setText(original, false);
                close.run();
                e.stopPropagation();
            }
        });
        field.addEventListener(UIEvents.ADDED, e -> field.focus());
        row.addChild(field);
        field.focus();
    }

    // ---- details -------------------------------------------------------------------------------

    /**
     * The notify's own fields first, under its type's name — what Persona shows under the class
     * name — then its colour, then where it sits, then "Trigger Settings" and "Advanced" folded
     * away. Read-only clips take no edit; the setters are gated rather than the rows, or a
     * read-only clip would take every edit and only Save refuse.
     *
     * <p>⚠️ Every row that a lane gesture can change is built with {@code forceUpdate}: a notify is
     * dragged along its track and its window's end is dragged, and the Time and Duration rows have
     * to follow the cursor. LDLib2 polls the supplier only under that flag.
     */
    @Override
    protected void inspectOne(ClipTimelineContext ctx, ClipTrack track, NotifyItem notify, ConfiguratorGroup group) {
        NotifyDocument document = document(ctx);
        boolean readOnly = !ctx.writable();
        // the notify's own rows, live on the object, under the type's name; the document hears
        // about each change. Through the type's own buildConfigurator, so a type may draw a row
        // the annotations cannot — a registry search over sounds, a Play button
        if (notify.instance() instanceof IConfigurable configurable) {
            ConfiguratorGroup props = new ConfiguratorGroup(notify.type().langKey(), false);
            configurable.buildConfigurator(props);
            // a bone field checks its name against the rig this editor is previewing — something
            // the field cannot know on its own, since the same notify is inspected beside a clip's
            // preview one day and a montage's the next
            for (var boneRow : boneRows(props)) {
                boneRow.checkAgainst(ctx::previewSkeleton);
            }
            Object[] last = {snapshot(document)};
            props.addEventListener(Configurator.CHANGE_EVENT, event -> {
                if (readOnly) {
                    return;
                }
                document.notifyEdited();
                Object after = snapshot(document);
                Object before = last[0];
                last[0] = after;
                ctx.pushApplied(
                        "es.clip.edit.notify",
                        () -> undoRestore(ctx, document, after),
                        () -> undoRestore(ctx, document, before));
                ctx.refreshPreview();
            });
            group.addConfigurator(props);
        }
        // Unreal's NotifyColor: the bar's colour, the type's until the author picks one
        ColorConfigurator colour = new ColorConfigurator(
                "es.clip.notify.color",
                notify::effectiveColor,
                value -> edit(
                        ctx, "es.clip.edit.notify", () -> document.setNotifyColor(notify, value == null ? 0 : value)),
                notify.type().color(),
                true);
        colour.setTips(Component.translatable("es.clip.notify.color.tips"));
        group.addConfigurator(colour);
        NumberConfigurator at = new NumberConfigurator(
                "es.clip.notify.time",
                notify::time,
                value -> edit(ctx, "es.clip.edit.notify", () -> document.moveNotify(notify, value.floatValue())),
                notify.time(),
                true);
        at.setRange(0f, Float.MAX_VALUE);
        group.addConfigurator(at);
        if (notify.isState()) {
            NumberConfigurator duration = new NumberConfigurator(
                    "es.clip.notify.duration",
                    notify::duration,
                    value -> edit(
                            ctx, "es.clip.edit.notify", () -> document.setNotifyDuration(notify, value.floatValue())),
                    notify.duration(),
                    true);
            duration.setRange(NotifyEvent.MIN_STATE_DURATION, Float.MAX_VALUE);
            group.addConfigurator(duration);
        }
        NumberConfigurator lane = new NumberConfigurator(
                "es.clip.notify.track",
                notify::track,
                value -> {
                    edit(ctx, "es.clip.edit.notify", () -> document.setNotifyTrack(notify, value.intValue()));
                    ctx.requestRebuild(); // it moved tracks, and tracks are rows
                },
                notify.track(),
                true);
        lane.setRange(0, Math.max(0, document.notifyTrackCount() - 1));
        group.addConfigurator(lane);
        group.addConfigurator(triggerRows(ctx, document, notify));
        group.addConfigurator(advancedRows(ctx, document, notify));
        placeInViewport(ctx, document, notify);
    }

    /**
     * A notify with a transform of its own gets the viewport's gizmo while it is the one thing
     * inspected — the timeline takes the gizmo away again whenever the inspection changes.
     *
     * <p>The handle writes the notify's fields live and tells the document; the drag is made one
     * history step by the viewport's bracket, before and after compared so a click that moved
     * nothing records nothing — the same rule {@code ClipRecorder} keeps for a bone.
     */
    private void placeInViewport(ClipTimelineContext ctx, NotifyDocument document, NotifyItem notify) {
        if (!(notify.instance() instanceof com.lowdragmc.entitystudio.core.notify.PlacedNotify placed)) {
            return;
        }
        // ⚠️⚠️ NOT gated on placed.isPlaced() here, and that was a real bug for one round: a notify
        // whose placement comes and goes with one of its own fields (an attack window switched between
        // Colliders and Shape) is inspected once and its rows are rebuilt by the selector WITHOUT this
        // method running again — so whether the gizmo existed depended on which mode the notify
        // happened to be in at the moment it was clicked. The handle is therefore always handed over,
        // and whether it is live is reconciled per frame by the preview that owns the gizmo (see
        // PreviewAttackVolume.placementIsLive).
        com.lowdragmc.entitystudio.core.notify.BoneLocator bones = ctx.previewBones();
        if (bones == null) {
            return; // no preview driver: nothing to place against
        }
        NotifyOffsetHandle handle = new NotifyOffsetHandle(placed, bones, ctx.previewBody(), ctx::writable, () -> {
            document.notifyEdited();
            ctx.refreshPreview();
        });
        ctx.focusTransform(handle, new TimelineHost.GizmoDrag() {
            @Nullable
            private Object before;

            private final org.joml.Vector3f offset = new org.joml.Vector3f();
            private final org.joml.Vector3f rotation = new org.joml.Vector3f();
            private final org.joml.Vector3f scale = new org.joml.Vector3f();

            @Override
            public void began() {
                before = snapshot(document);
                offset.set(placed.locationOffset());
                rotation.set(placed.rotationOffset());
                scale.set(placed.scale());
            }

            @Override
            public void ended() {
                Object was = before;
                before = null;
                if (was == null
                        || (offset.equals(placed.locationOffset())
                                && rotation.equals(placed.rotationOffset())
                                && scale.equals(placed.scale()))) {
                    return; // a click, not a drag
                }
                Object after = snapshot(document);
                ctx.pushApplied(
                        "es.clip.edit.notify",
                        () -> undoRestore(ctx, document, after),
                        () -> undoRestore(ctx, document, was));
            }
        });
    }

    /** Every bone field under {@code element}, wherever the type's configurator put it. */
    private static List<com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator> boneRows(
            UIElement element) {
        List<com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator> found = new ArrayList<>();
        collectBoneRows(element, found);
        return found;
    }

    private static void collectBoneRows(
            UIElement element, List<com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator> out) {
        if (element instanceof com.lowdragmc.entitystudio.gui.editor.configurator.BoneNameConfigurator row) {
            out.add(row);
        }
        for (UIElement child : element.getChildren()) {
            collectBoneRows(child, out);
        }
    }

    /** Persona's "Advanced" expander on the notify: {@code bShouldFireInEditor}. */
    private Configurator advancedRows(ClipTimelineContext ctx, NotifyDocument document, NotifyItem notify) {
        ConfiguratorGroup advanced = new ConfiguratorGroup("es.clip.notify.advanced", true);
        var inEditor = new BooleanConfigurator(
                "es.clip.notify.fire_in_editor",
                notify::fireInEditor,
                value -> edit(ctx, "es.clip.edit.notify", () -> document.setNotifyFireInEditor(notify, value)),
                true,
                true);
        inEditor.setTips(Component.translatable("es.clip.notify.fire_in_editor.tips"));
        advanced.addConfigurator(inEditor);
        return advanced;
    }

    /** Persona's "Trigger Settings" — when it fires, and where ({@code AnimNotifyDetails.cpp:419-435}). */
    private Configurator triggerRows(ClipTimelineContext ctx, NotifyDocument document, NotifyItem notify) {
        ConfiguratorGroup trigger = new ConfiguratorGroup("es.clip.notify.trigger", true);
        NumberConfigurator threshold = new NumberConfigurator(
                "es.clip.notify.weight_threshold",
                notify::triggerWeightThreshold,
                value -> edit(
                        ctx,
                        "es.clip.edit.notify",
                        () -> document.setNotifyWeightThreshold(notify, value.floatValue())),
                NotifyEvent.DEFAULT_WEIGHT_THRESHOLD,
                true);
        threshold.setRange(0f, 1f);
        threshold.setTips(Component.translatable("es.clip.notify.weight_threshold.tips"));
        trigger.addConfigurator(threshold);
        if (!notify.isState()) {
            // a state never rolls (AnimNotifyQueue.cpp:48); Persona hides the row for one too
            NumberConfigurator chance = new NumberConfigurator(
                    "es.clip.notify.chance",
                    notify::triggerChance,
                    value -> edit(
                            ctx, "es.clip.edit.notify", () -> document.setNotifyChance(notify, value.floatValue())),
                    1f,
                    true);
            chance.setRange(0f, 1f);
            chance.setTips(Component.translatable("es.clip.notify.chance.tips"));
            trigger.addConfigurator(chance);
        }
        var dedicated = new BooleanConfigurator(
                "es.clip.notify.dedicated_server",
                notify::triggerOnDedicatedServer,
                value -> edit(ctx, "es.clip.edit.notify", () -> document.setNotifyDedicatedServer(notify, value)),
                true,
                true);
        dedicated.setTips(Component.translatable("es.clip.notify.dedicated_server.tips"));
        trigger.addConfigurator(dedicated);
        var follower = new BooleanConfigurator(
                "es.clip.notify.follower",
                notify::triggerOnFollower,
                value -> edit(ctx, "es.clip.edit.notify", () -> document.setNotifyFollower(notify, value)),
                false,
                true);
        follower.setTips(Component.translatable("es.clip.notify.follower.tips"));
        trigger.addConfigurator(follower);
        if (document.notifySource() == NotifySource.MONTAGE && !notify.type().isNativeBranchingPoint()) {
            // montage only, and not for a type that always is one: Unreal's MontageTickType
            var branching = new BooleanConfigurator(
                    "es.clip.notify.branching_point",
                    () -> notify.tickType() == NotifyTickType.BRANCHING_POINT,
                    value -> edit(
                            ctx,
                            "es.clip.edit.notify",
                            () -> document.setNotifyTickType(
                                    notify, value ? NotifyTickType.BRANCHING_POINT : NotifyTickType.QUEUED)),
                    false,
                    true);
            branching.setTips(Component.translatable("es.clip.notify.branching_point.tips"));
            trigger.addConfigurator(branching);
        }
        return trigger;
    }

    /** A retyped bar label goes to the notify's name when it has one; other types keep their own label. */
    @Override
    protected void relabel(TimelineDocument document, NotifyItem point, String label) {
        ((NotifyDocument) document).relabelNotify(point, label);
    }

    /** Everything but time travels with a copied notify — the type, its fields, its width, its switches. */
    @Override
    protected CompoundTag extraOf(NotifyItem point) {
        return NotifyCodec.write(point.toEvent(Float.MAX_VALUE));
    }

    @Override
    protected void applyExtra(TimelineDocument document, NotifyItem point, @Nullable CompoundTag extra) {
        if (extra == null) {
            return;
        }
        NotifyDocument lanes = (NotifyDocument) document;
        NotifyEvent copied = NotifyCodec.read(extra, lanes.notifySource());
        lanes.replaceNotify(point, copied.instance());
        lanes.setNotifyDuration(point, copied.duration());
        lanes.setNotifyWeightThreshold(point, copied.triggerWeightThreshold());
        lanes.setNotifyChance(point, copied.triggerChance());
        lanes.setNotifyDedicatedServer(point, copied.triggerOnDedicatedServer());
        lanes.setNotifyFollower(point, copied.triggerOnFollower());
        lanes.setNotifyTickType(point, copied.tickType());
        lanes.setNotifyFireInEditor(point, copied.fireInEditor());
        lanes.setNotifyColor(point, copied.color());
    }

    // ---- undo snapshot -------------------------------------------------------------------------

    /**
     * The whole notify list plus the track names, restored wholesale.
     *
     * <p>Snapshot/restore rather than per-notify inverse operations — Photon's shape, and it
     * sidesteps the object-identity trap the previous version fell into: an undo that re-created a
     * notify left every other history entry pointing at an object the document no longer held.
     */
    private record NotifySnapshot(List<NotifyItem> notifies, List<String> tracks) {}

    @Override
    protected Object snapshot(TimelineDocument document) {
        NotifyDocument lanes = (NotifyDocument) document;
        List<NotifyItem> copies = new ArrayList<>();
        for (NotifyItem notify : lanes.notifies()) {
            // ⚠️ copied: the snapshot is what an undo restores, and a live reference to the very
            // object the author is editing would restore whatever it had become
            copies.add(notify.copy());
        }
        return new NotifySnapshot(copies, new ArrayList<>(lanes.notifyTrackNames()));
    }

    @Override
    protected void restore(TimelineDocument document, Object snapshot) {
        NotifyDocument lanes = (NotifyDocument) document;
        NotifySnapshot s = (NotifySnapshot) snapshot;
        lanes.replaceNotifies(s.notifies(), s.tracks());
    }

    /** Times <b>and</b> durations: a resize that changed no start is still a change. */
    @Override
    protected boolean sameTimes(Object a, Object b) {
        List<NotifyItem> x = ((NotifySnapshot) a).notifies();
        List<NotifyItem> y = ((NotifySnapshot) b).notifies();
        return sameFloats(each(x, NotifyItem::time), each(y, NotifyItem::time))
                && sameFloats(each(x, NotifyItem::duration), each(y, NotifyItem::duration));
    }

    private static List<Float> each(List<NotifyItem> notifies, java.util.function.Function<NotifyItem, Float> of) {
        List<Float> out = new ArrayList<>(notifies.size());
        for (NotifyItem notify : notifies) {
            out.add(of.apply(notify));
        }
        return out;
    }

    /** Whether two snapshots say the same thing — by the saved form, which covers the notifies' fields too. */
    private static boolean sameSnapshot(Object a, Object b) {
        NotifySnapshot x = (NotifySnapshot) a;
        NotifySnapshot y = (NotifySnapshot) b;
        if (!x.tracks().equals(y.tracks())
                || x.notifies().size() != y.notifies().size()) {
            return false;
        }
        for (int i = 0; i < x.notifies().size(); i++) {
            NotifyItem p = x.notifies().get(i);
            NotifyItem q = y.notifies().get(i);
            if (p.id() != q.id()
                    || p.track() != q.track()
                    || p.time() != q.time()
                    || p.duration() != q.duration()
                    || !NotifyCodec.write(p.toEvent(Float.MAX_VALUE))
                            .equals(NotifyCodec.write(q.toEvent(Float.MAX_VALUE)))) {
                return false;
            }
        }
        return true;
    }
}
