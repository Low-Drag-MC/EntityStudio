package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameGizmo;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The slot being worked on in the timeline, drawn into the level and moved there: in free view, the path it takes
 * over the sequence's length, a mark at each of its position's keys, where a camera stands and what it frames at the
 * playhead as it really looks there — and the handles that move and turn it, each drag written as a key at the
 * playhead.
 *
 * <p>So what a number does is seen where it does it: a key's place is a point in the level, the stretch between two
 * keys is a line an eased key bends, and a key is put where its body should be by dragging the body there.
 *
 * <p>Of one slot at a time, the one picked: everything of every slot at once is a tangle nobody reads. And with a
 * track of it picked that is about something else in the level — what a camera looks at, what it is focused on — a
 * line to that as well.
 *
 * <p>Only in free view. Through the sequence's own shots the picture is what a player will see, and nothing is drawn
 * over that.
 *
 * @implNote Unreal's Sequencer in the level viewport: a transform section's 3D trajectory with its keys, shown for
 *     what is selected ({@code EShow3DTrajectory::EST_OnlyWhenSelected}), a camera's frustum, and the transform widget
 *     on the selected binding with a key set at the current time when it is moved. The handles are the Game view's
 *     ({@link GameGizmo}), their tool and space the Scene's.
 */
final class SequenceWorldView {

    /** How far apart in time two points of a drawn path are at most, and how many a path has at most. */
    private static final float STEP = 1f / 30f;

    private static final int MOST_POINTS = 600;

    /** Half the side of the mark at a key, in blocks; and of the one at the playhead. */
    private static final double KEY = 0.07;

    private static final double KEY_AT_PLAYHEAD = 0.12;

    /** Furthest a drag takes a slot from where it was grabbed, in blocks. */
    private static final double REACH = 64;

    /** How near the pointer a key's mark is picked, in pixels of the picture. */
    private static final double PICK_PIXELS = 9;

    /** How far in front of a camera its frame is drawn, in blocks. */
    private static final float FRAME_AT = 1.2f;

    /** The field of view a camera with no track for its own is drawn with: the game's default. */
    private static final float PLAIN_FOV = 70f;

    /** How long the line that says which way a body faces or a light shines is, in blocks. */
    private static final float FACING = 0.7f;

    /** Less of a roll than this, in degrees, on something whose roll is not keyed is no roll: not written. */
    private static final float NO_ROLL = 0.05f;

    private static final int PLAYHEAD_COLOUR = 0xFFFFFFFF;

    private final SequenceEditorPreview preview;
    private final Supplier<SequenceTimelineView> timeline;

    /** Which of the gizmo's tools is out, and in which space its handles lie: the Scene's gizmo, where there is one. */
    private final Supplier<TransformGizmo> tools;

    private final SequencePoses poses;
    private final GameGizmo gizmo = new GameGizmo();

    @Nullable
    private SlotPose pose;

    SequenceWorldView(
            SequenceEditorPreview preview, Supplier<SequenceTimelineView> timeline, Supplier<TransformGizmo> tools) {
        this.preview = preview;
        this.timeline = timeline;
        this.tools = tools;
        this.poses = new SequencePoses(preview.state().document);
    }

    // ---- whose view the level draws ----

    /** The view that draws into the level: the one whose picture is on the screen, in free view. */
    private static WeakReference<SequenceWorldView> shown = new WeakReference<>(null);

    /** How long after its picture was last drawn a view goes on drawing into the level, in milliseconds. */
    private static final long LINGER = 300;

    /** When the picture was last drawn showing this view. */
    private long framed;

    /** Whether anything of the sequence is to be drawn in the level: its preview on, laid out, and looked at freely. */
    boolean isShown() {
        return preview.isFreeView() && preview.origin() != null;
    }

    /** Once a frame, by the picture as it is drawn: whether this is the view the level draws. */
    void frame(boolean pictureShown, double u, double v) {
        if (pictureShown && isShown()) {
            shown = new WeakReference<>(this);
            framed = Util.getMillis();
        } else if (shown.get() == this) {
            shown = new WeakReference<>(null);
        }
        aim();
        gizmo.frame(tools.get(), u, v, 0);
    }

    /**
     * The view the level draws now. Not one whose picture has stopped being drawn: a tab behind another draws nothing
     * and so says nothing here either, and its paths would stay in the level for the Game view to show.
     */
    @Nullable
    private static SequenceWorldView drawn() {
        SequenceWorldView view = shown.get();
        return view != null && view.isShown() && Util.getMillis() - view.framed < LINGER ? view : null;
    }

    // ---- the slot picked ----

    /** The slot drawn in the level and handled there: the one being worked on in the timeline. */
    @Nullable
    private Slot picked() {
        return isShown() ? timeline.get().selectedSlot() : null;
    }

    /** What plays {@code slot} in the level just now; null with nothing playing it. */
    @Nullable
    private SequenceTarget playing(Slot slot) {
        return preview.target(slot);
    }

    /**
     * Where {@code slot} stands at the playhead, in the level: where the sequence keys it, read from the document so
     * a drag is seen at once — or, for one whose place is not keyed at all, where what plays it stands. Null for one
     * that is neither keyed nor played.
     */
    @Nullable
    private Vec3 standing(Slot slot) {
        SequenceOrigin origin = preview.origin();
        SequencePoses.Track track = poses.of(slot);
        if (origin == null) {
            return null;
        }
        if (track != null && track.placed()) {
            Vector3f local = track.position(preview.state().playhead());
            return origin.toLevel(local.x, local.y, local.z);
        }
        SequenceTarget target = playing(slot);
        if (target == null) {
            return null;
        }
        Entity body = target.entity();
        return body != null ? body.getPosition(FrameTime.partialTicks()) : target.point("", FrameTime.partialTicks());
    }

    /**
     * Whether a look-at keeps {@code slot} turned: what its facing is keyed at is then not which way it faces. Not a
     * look-at that names nothing yet, or something the sequence no longer has — that one turns nothing.
     */
    private boolean isKeptTurned(Slot slot) {
        for (Row row : slot.rows) {
            if (row.type == SequenceRowTypes.LOOK_AT && slotNamed(row.text("target")) != null) {
                return true;
            }
        }
        return false;
    }

    /** The slot a track names by its id, as it keeps it; null for none chosen, and for one that is gone. */
    @Nullable
    private Slot slotNamed(String id) {
        try {
            return id.isEmpty() ? null : preview.state().document.slot(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---- the handles ----

    /** The slot the handles are on; null with none. */
    @Nullable
    Slot handled() {
        return pose == null ? null : pose.slot();
    }

    /** Whether the handles are on a body, which is turned in its own space: about up, and about its own right. */
    boolean handledTurnsAsBody() {
        return pose != null && pose.turnsAsBody();
    }

    /** Whether the slot the handles are on is kept turned by a look-at, and so has no rings to turn it by. */
    boolean handledIsKeptTurned() {
        Slot slot = handled();
        return slot != null && isKeptTurned(slot);
    }

    boolean isDragging() {
        return gizmo.isDragging();
    }

    /** Where the drag has got to, for beside the pointer; null between drags. */
    @Nullable
    String readout() {
        return gizmo.isDragging() ? gizmo.readout() : null;
    }

    /** Onto the slot picked in the timeline, when the sequence may be changed and is laid out in the level. */
    private void aim() {
        if (gizmo.isDragging()) {
            return;
        }
        Slot slot = preview.state().writable ? picked() : null;
        if (slot == null) {
            pose = null;
            gizmo.aimAt(null);
        } else if (pose == null || !pose.slot.id.equals(slot.id)) {
            pose = new SlotPose(slot);
            gizmo.aimAt(pose);
        }
    }

    /** @return whether a handle was pressed at the picture's {@code u, v}, its drag begun */
    boolean press(double u, double v) {
        return pose != null && gizmo.press(u, v);
    }

    void release() {
        gizmo.release();
    }

    /**
     * The drag undone: the sequence as it was when the handle was pressed — no key where the drag made one, and no
     * step of History for a drag that came to nothing.
     */
    void cancel() {
        if (pose != null) {
            pose.cancelling = true;
        }
        gizmo.cancel();
    }

    /** The picture's {@code u, v} of a point along the handle on {@code axis}; null with no handles, or off screen. */
    @Nullable
    double[] arrowForTests(int axis, double along) {
        return gizmo.arrowForTests(axis, along);
    }

    /** The picture's {@code u, v} of the ring about {@code axis} at {@code degrees} round it; null as the arrows are. */
    @Nullable
    double[] ringForTests(int axis, double degrees) {
        return gizmo.ringForTests(axis, degrees);
    }

    /**
     * A slot at the playhead as the gizmo's handles hold it: where the document has it, in the level, and a drag
     * written back as a key at the playhead — of where it stands for a move, of which way it faces for a turn. One
     * drag is one step of History.
     *
     * <p>A body is turned as a body is: about up for its yaw, about its own right for its pitch. A camera or a light
     * stands in the level by itself and is turned any way at all, its roll with the rest — unless a look-at keeps it
     * turned, and then it is not turned by hand at all.
     */
    private final class SlotPose implements GameGizmo.Posed {

        private final Slot slot;

        /** Null between drags. */
        @Nullable
        private Vec3 grabbedAt;

        private Vector3f grabbedAtAsGiven = new Vector3f();

        /** In the level, as an entity's. */
        private float grabbedYaw;

        private float grabbedPitch;

        /** The yaw the sequence had it at when grabbed, in the sequence's own numbers: what a turn is added to. */
        private float grabbedLocalYaw;

        private Vec3 nowAt = Vec3.ZERO;

        /** In the level, and not folded into a half turn either way: a drag round and round goes on counting. */
        private float nowYaw;

        private float nowPitch;

        /** As the yaw is: counted on past a half turn. */
        private float nowRoll;

        /** The sequence as it was when the drag began, and whether the drag has changed it. */
        @Nullable
        private CompoundTag before;

        private int versionBefore;

        /** The drag is being undone: what it wrote is taken back as it is let go of, and nothing is remembered. */
        private boolean cancelling;

        SlotPose(Slot slot) {
            this.slot = slot;
        }

        /** The slot as the document has it now: an undo makes every slot again. */
        @Nullable
        Slot slot() {
            return preview.state().document.slot(slot.id);
        }

        /**
         * The moment a drag keys: where the playhead was as the handle was grabbed, wherever it has gone since. Keyed
         * at the playhead as it moves (the sequence playing, a transport key pressed mid-drag), a drag would leave a
         * key at every frame along the way, each of them the pose it was grabbed at.
         */
        private float time() {
            return grabbedAt != null ? grabbedTime : preview.state().playhead();
        }

        private float grabbedTime;

        @Nullable
        private SequencePoses.Track track() {
            Slot now = slot();
            return now == null ? null : poses.of(now);
        }

        private Vec3 at() {
            Slot now = slot();
            Vec3 at = now == null ? null : standing(now);
            if (at != null) {
                return at;
            }
            SequenceOrigin origin = preview.origin();
            return origin == null ? Vec3.ZERO : origin.position();
        }

        private float localYaw() {
            SequencePoses.Track track = track();
            return track == null ? 0f : track.yaw(time());
        }

        private float yaw() {
            SequenceOrigin origin = preview.origin();
            return (origin == null ? 0f : origin.yaw()) + localYaw();
        }

        private float pitch() {
            SequencePoses.Track track = track();
            return track == null ? 0f : track.pitch(time());
        }

        private float roll() {
            SequencePoses.Track track = track();
            return track == null ? 0f : track.roll(time());
        }

        @Override
        public boolean turnsAsBody() {
            Slot now = slot();
            return now == null || !now.kind.isBuiltIn();
        }

        @Override
        public boolean turns() {
            Slot now = slot();
            return now != null && !isKeptTurned(now);
        }

        @Override
        public void grab() {
            // held where it is while it is handled
            preview.pause();
            grabbedTime = preview.state().playhead();
            grabbedAt = at();
            grabbedAtAsGiven = floats(grabbedAt);
            grabbedYaw = yaw();
            grabbedPitch = pitch();
            grabbedLocalYaw = localYaw();
            nowAt = grabbedAt;
            nowYaw = grabbedYaw;
            nowPitch = grabbedPitch;
            nowRoll = roll();
            cancelling = false;
            before = preview.state().document.snapshot();
            versionBefore = preview.state().document.version();
        }

        @Override
        public void letGo() {
            if (grabbedAt == null) {
                return;
            }
            grabbedAt = null;
            SequenceDocument document = preview.state().document;
            CompoundTag was = before;
            before = null;
            boolean undone = cancelling;
            cancelling = false;
            if (was == null || document.version() == versionBefore) {
                return;
            }
            SequenceTimelineView rows = timeline.get();
            if (undone) {
                // as it was: the gizmo's own putting back wrote a key of the old place, and a key is not no key
                SequenceSettingsRowEditor.restore(rows, document, was);
                return;
            }
            CompoundTag after = document.snapshot();
            rows.pushApplied(
                    "es.sequence.edit.key_from_view",
                    () -> SequenceSettingsRowEditor.restore(rows, document, after),
                    () -> SequenceSettingsRowEditor.restore(rows, document, was));
            rows.requestRebuild();
        }

        @Override
        public Vector3f position() {
            return floats(grabbedAt != null ? nowAt : at());
        }

        @Override
        public Quaternionf rotation() {
            boolean held = grabbedAt != null;
            float yaw = held ? nowYaw : yaw();
            if (turnsAsBody()) {
                // its pitch is not in the turn: the rings are drawn in it, and the one about up has to stay level
                return new Quaternionf().rotationY(-yaw * Mth.DEG_TO_RAD);
            }
            return Orientation.toQuaternion(yaw, held ? nowPitch : pitch(), held ? nowRoll : roll(), new Quaternionf());
        }

        /** As an offset from the grab, in doubles, so the axes a drag did not move stay exact. */
        @Override
        public void position(Vector3f position) {
            SequenceOrigin origin = preview.origin();
            Slot now = slot();
            if (grabbedAt == null || origin == null || now == null || !position.isFinite()) {
                return;
            }
            Vec3 offset = new Vec3(
                    position.x - grabbedAtAsGiven.x, position.y - grabbedAtAsGiven.y, position.z - grabbedAtAsGiven.z);
            // towards the horizon a handle meets its plane or line ever further out: no further than this
            if (offset.lengthSqr() > REACH * REACH) {
                offset = offset.normalize().scale(REACH);
            }
            Vec3 to = grabbedAt.add(offset);
            if (to.distanceToSqr(nowAt) < 1e-8) {
                return;
            }
            nowAt = to;
            Vector3f local = origin.fromLevel(to);
            preview.state().document.keyPosition(now, time(), local.x, local.y, local.z);
        }

        @Override
        public void rotation(Quaternionf rotation) {
            SequenceOrigin origin = preview.origin();
            Slot now = slot();
            if (grabbedAt == null || origin == null || now == null || !rotation.isFinite()) {
                return;
            }
            if (turnsAsBody() ? !turnAsBody(rotation) : !turnFreely(rotation)) {
                return;
            }
            // The yaw it had, and how far it has been turned: never folded into a half turn either way. A facing
            // keyed 0 and then 270 goes three quarters round, and a touch of its second key is not to send it a
            // quarter round the other way.
            SequenceDocument document = preview.state().document;
            document.keyFacing(now, time(), grabbedLocalYaw + (nowYaw - grabbedYaw), nowPitch);
            if (!turnsAsBody()) {
                SequencePoses.Track track = poses.of(now);
                // a roll nobody keyed and nobody gave it is not keyed for having been near: a turn about up alone
                // comes back a rounding off level
                if (track != null && track.rolled() || Math.abs(nowRoll) > NO_ROLL) {
                    document.keyRoll(now, time(), nowRoll);
                }
            }
        }

        /**
         * A body's turn since the grab, read off the ring it is on: about up a yaw, about its right a pitch. Not off
         * where the front points: past a quarter turn about a level axis the front swings over and that yaw jumps by
         * half a turn.
         *
         * @return whether it turned it at all
         */
        private boolean turnAsBody(Quaternionf rotation) {
            TransformGizmo.Handle ring = gizmo.dragHandle();
            Quaternionf turn =
                    new Quaternionf().rotationY(grabbedYaw * Mth.DEG_TO_RAD).mul(rotation);
            if (ring == TransformGizmo.Handle.AXIS_Y) {
                float yaw = Mth.wrapDegrees(grabbedYaw - (float) Math.toDegrees(2 * Math.atan2(turn.y, turn.w)));
                // the short way round from where the drag had it, added on: a ring dragged past half a turn goes on
                float turned = Mth.wrapDegrees(yaw - nowYaw);
                if (Math.abs(turned) < 1e-3f) {
                    return false;
                }
                nowYaw += turned;
                return true;
            }
            if (ring == TransformGizmo.Handle.AXIS_X) {
                float pitch =
                        Mth.clamp(grabbedPitch + (float) Math.toDegrees(2 * Math.atan2(turn.x, turn.w)), -90f, 90f);
                if (Math.abs(pitch - nowPitch) < 1e-3f) {
                    return false;
                }
                nowPitch = pitch;
                return true;
            }
            return false;
        }

        /**
         * What stands in the level by itself, turned any way: the three angles the turn it was handed is made of, the
         * yaw and the roll each taken the short way round from where the drag had them.
         *
         * @return whether it turned it at all
         */
        private boolean turnFreely(Quaternionf rotation) {
            Vector3f angles = Orientation.yawPitchRollOf(new Quaternionf(rotation), new Vector3f());
            float yawed = Mth.wrapDegrees(angles.x - nowYaw);
            float rolled = Mth.wrapDegrees(angles.z - nowRoll);
            float pitch = Mth.clamp(angles.y, -90f, 90f);
            if (Math.abs(yawed) < 1e-3f && Math.abs(rolled) < 1e-3f && Math.abs(pitch - nowPitch) < 1e-3f) {
                return false;
            }
            nowYaw += yawed;
            nowRoll += rolled;
            nowPitch = pitch;
            return true;
        }

        @Override
        public Vector3f localPosition() {
            return position();
        }

        @Override
        public Quaternionf localRotation() {
            return rotation();
        }

        @Override
        public Vector3f localScale() {
            return new Vector3f(1, 1, 1);
        }

        @Override
        public void localPosition(Vector3f localPosition) {
            position(localPosition);
        }

        @Override
        public void localRotation(Quaternionf localRotation) {
            rotation(localRotation);
        }

        @Override
        public void localScale(Vector3f localScale) {}
    }

    private static Vector3f floats(Vec3 at) {
        return new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }

    // ---- a key picked in the picture ----

    /** A key of a slot's position, as it is picked: which slot's, and at what moment. */
    record PickedKey(Slot slot, float time) {}

    /**
     * The key of the picked slot whose mark is nearest the picture's {@code u, v}, within a few pixels of it; null
     * for none.
     *
     * @param width  the picture's, in pixels
     * @param height the picture's, in pixels
     */
    @Nullable
    PickedKey keyAt(double u, double v, double width, double height) {
        SequenceOrigin origin = preview.origin();
        Slot slot = picked();
        SequencePoses.Track track = slot == null ? null : poses.of(slot);
        if (origin == null || track == null || !track.placed()) {
            return null;
        }
        PickedKey nearest = null;
        double best = PICK_PIXELS * PICK_PIXELS;
        for (float time : track.keys()) {
            Vector3f local = track.position(time);
            double[] at = GameSelection.toPicture(origin.toLevel(local.x, local.y, local.z));
            if (at == null) {
                continue;
            }
            double dx = (at[0] - u) * width;
            double dy = (at[1] - v) * height;
            if (dx * dx + dy * dy < best) {
                best = dx * dx + dy * dy;
                nearest = new PickedKey(slot, time);
            }
        }
        return nearest;
    }

    /** The picture's {@code u, v} of the mark of {@code slot}'s key at {@code time}; null off screen. */
    @Nullable
    double[] markForTests(Slot slot, float time) {
        SequenceOrigin origin = preview.origin();
        SequencePoses.Track track = poses.of(slot);
        if (origin == null || track == null) {
            return null;
        }
        Vector3f local = track.position(time);
        return GameSelection.toPicture(origin.toLevel(local.x, local.y, local.z));
    }

    /**
     * What is drawn in the level, for a test to count: the picked slot's name (empty with none), how many keys are
     * marked along its path, and whether a line is drawn to what a picked track of it looks at or is focused on.
     */
    record Drawn(String slot, int keys, boolean aimed) {}

    private static final Drawn NOTHING = new Drawn("", 0, false);

    /** How many times the level has been drawn over, and what the last of them drew of this view. */
    private static int passes;

    private int drawnPass = -1;
    private Drawn drawnLast = NOTHING;

    /** What the last pass over the level drew of this view — noted as it was drawn, not worked out from what is picked. */
    Drawn drawnForTests() {
        return drawnPass == passes ? drawnLast : NOTHING;
    }

    /** Which way the camera of {@code slot} is drawn looking, as a yaw and a pitch in the level; null when not drawn. */
    @Nullable
    float[] framedForTests(Slot slot) {
        Vec3 at = standing(slot);
        if (at == null || slot.kind != SequenceBinding.Kind.CAMERA) {
            return null;
        }
        Vector3f angles = new Vector3f();
        CameraView.lensAngles(lens(slot).rotation, angles);
        return new float[] {angles.x, angles.y, angles.z};
    }

    // ---- drawn into the level ----

    private final CameraView lens = new CameraView();

    /**
     * The lens of a camera as the playing last had it, and whose it was: what is drawn of it between the moment the
     * sequence is changed and the moment the playing of it as changed arrives — a fifth of a second and more, while
     * an edit goes on — when for a frame or two nothing is playing it at all.
     */
    private final CameraView played = new CameraView();

    @Nullable
    private UUID playedOf;

    /**
     * The lens of the camera in {@code slot} at the playhead.
     *
     * <p>Which way it looks is read from its keys, like where it stands: a ring dragged is seen turning the frame as
     * it is dragged, not a moment later when the playing has caught up. But for a camera a look-at keeps turned,
     * whose keys say nothing of which way it looks: that one is drawn as it really is in the level.
     *
     * <p>Its angle and the shape of its film are the lens's own as the playing has them — several properties' doing
     * between them (a field of view or a focal length, a film's width and height) — and its keys' with nothing ever
     * played.
     */
    private CameraView lens(Slot slot) {
        SequenceTarget target = playing(slot);
        if (target != null && CameraComponent.standingView(target.local(), FrameTime.partialTicks(), played)) {
            playedOf = slot.id;
        }
        boolean known = slot.id.equals(playedOf);
        float playhead = preview.state().playhead();
        if (known && isKeptTurned(slot)) {
            lens.rotation.set(played.rotation);
        } else {
            SequenceOrigin origin = preview.origin();
            SequencePoses.Track track = poses.of(slot);
            // the lens's own roll, a property of the camera, is on top of whichever way the transform leans it
            CameraView.lensRotation(
                    (origin == null ? 0f : origin.yaw()) + (track == null ? 0f : track.yaw(playhead)),
                    track == null ? 0f : track.pitch(playhead),
                    (track == null ? 0f : track.roll(playhead)) + poses.lens(slot, "roll", playhead, 0f),
                    lens.rotation);
        }
        lens.fov = known ? played.fov : poses.lens(slot, "fieldOfView", playhead, 0f);
        lens.aspect = known ? played.aspect : 0f;
        return lens;
    }

    /** What a picked track of {@code slot} is about, somewhere else in the level: where, and in what colour. */
    private record Aim(Vec3 at, int colour) {}

    /**
     * Where the track picked in the timeline has {@code slot} look or focus, when it is a look-at or a focus of that
     * slot's: the point itself as the playing has it, or where the sequence keys the other slot with nothing playing.
     * Null for any other row, and for one that names nothing that is anywhere.
     */
    @Nullable
    private Aim aimedAt(Slot slot) {
        Row row = timeline.get().selectedRow();
        boolean look = row != null && row.type == SequenceRowTypes.LOOK_AT;
        if (row == null || !look && row.type != SequenceRowTypes.FOCUS || !slot.rows.contains(row)) {
            return null;
        }
        Slot other = slotNamed(row.text("target"));
        if (other == null) {
            return null;
        }
        SequenceTarget target = playing(other);
        Vec3 at = target == null ? null : target.point(row.text("object"), FrameTime.partialTicks());
        if (at == null) {
            at = standing(other);
        }
        if (at == null) {
            return null;
        }
        return new Aim(look ? at.add(0, row.number("height"), 0) : at, row.type.tint());
    }

    /**
     * The path, the keys and — for a camera — the frame of the slot picked in the sequence whose picture is on the
     * screen in free view, into the level.
     *
     * <p>Heavy lines, and through whatever is in front of them: the picture they are looked at in is the game's frame
     * drawn small, where a line of the game's own weight is a hair; and a path that goes behind a wall or under the
     * ground is the one its author most needs to see.
     *
     * @param cameraAt where the frame is drawn from
     */
    public static void drawPaths(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cameraAt) {
        passes++;
        SequenceWorldView view = drawn();
        SequenceOrigin origin = view == null ? null : view.preview.origin();
        Slot slot = view == null ? null : view.picked();
        if (view == null || origin == null || slot == null) {
            return;
        }
        int marked = 0;
        boolean aimed = false;
        RenderType heavy = ESRenderTypes.thickNoDepthLines();
        VertexConsumer lines = buffers.getBuffer(heavy);
        float playhead = view.preview.state().playhead();
        int colour = SequenceIcons.colourOf(slot.kind);
        SequencePoses.Track track = view.poses.of(slot);
        if (track != null && track.placed()) {
            path(pose, lines, cameraAt, origin, track, colour);
            for (float time : track.keys()) {
                Vector3f local = track.position(time);
                boolean here = Math.abs(time - playhead) < 1e-3f;
                mark(
                        pose,
                        lines,
                        cameraAt,
                        origin.toLevel(local.x, local.y, local.z),
                        here ? KEY_AT_PLAYHEAD : KEY,
                        here ? PLAYHEAD_COLOUR : colour);
                marked++;
            }
        }
        Vec3 at = view.standing(slot);
        if (at != null) {
            float yaw = origin.yaw() + (track == null ? 0f : track.yaw(playhead));
            float pitch = track == null ? 0f : track.pitch(playhead);
            if (slot.kind == SequenceBinding.Kind.CAMERA) {
                frame(pose, lines, cameraAt, at, view.lens(slot), colour);
            } else if (slot.kind == SequenceBinding.Kind.LIGHT) {
                mark(pose, lines, cameraAt, at, KEY_AT_PLAYHEAD, colour);
                // which way a spot shines
                line(
                        pose,
                        lines,
                        cameraAt,
                        at,
                        at.add(Vec3.directionFromRotation(pitch, yaw).scale(FACING)),
                        colour);
            } else {
                // which way a body faces, along the ground from its feet: as it is, when something else turns it
                SequenceTarget target = view.isKeptTurned(slot) ? view.playing(slot) : null;
                Entity body = target == null ? null : target.entity();
                Vec3 ahead = at.add(Vec3.directionFromRotation(0f, body != null ? body.getYRot() : yaw)
                        .scale(FACING));
                line(pose, lines, cameraAt, at.add(0, 0.05, 0), ahead.add(0, 0.05, 0), colour);
            }
            Aim aim = view.aimedAt(slot);
            if (aim != null) {
                line(pose, lines, cameraAt, at, aim.at(), aim.colour());
                mark(pose, lines, cameraAt, aim.at(), KEY_AT_PLAYHEAD, aim.colour());
                aimed = true;
            }
        }
        buffers.endBatch(heavy);
        view.drawnLast = new Drawn(slot.name, marked, aimed);
        view.drawnPass = passes;
    }

    /** The handles, after the level: drawn over it, as the Game view's are. */
    public static void drawHandles(
            Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers, float partialTicks) {
        SequenceWorldView view = drawn();
        if (view != null && view.pose != null) {
            view.gizmo.draw(cameraTurn, cameraAt, buffers, partialTicks);
        }
    }

    private static void path(
            PoseStack pose,
            VertexConsumer lines,
            Vec3 cameraAt,
            SequenceOrigin origin,
            SequencePoses.Track track,
            int colour) {
        float from = track.firstKey();
        float to = track.lastKey();
        if (to - from < 1e-4f) {
            return;
        }
        int steps = Math.min(MOST_POINTS, Math.max(2, (int) Math.ceil((to - from) / STEP)));
        Vec3 last = null;
        for (int i = 0; i <= steps; i++) {
            Vector3f local = track.position(from + (to - from) * i / steps);
            Vec3 at = origin.toLevel(local.x, local.y, local.z);
            if (last != null && last.distanceToSqr(at) > 1e-10) {
                line(pose, lines, cameraAt, last, at, colour);
            }
            last = at;
        }
    }

    /** A camera at {@code at} looking as {@code lens} does: its eye, and the frame it sees a little way out. */
    private static void frame(
            PoseStack pose, VertexConsumer lines, Vec3 cameraAt, Vec3 at, CameraView lens, int colour) {
        Vec3 forward = of(lens.rotation.transform(new Vector3f(0f, 0f, -1f)));
        Vec3 right = of(lens.rotation.transform(new Vector3f(1f, 0f, 0f)));
        Vec3 up = of(lens.rotation.transform(new Vector3f(0f, 1f, 0f)));
        float fieldOfView = lens.fov > 0f ? lens.fov : PLAIN_FOV;
        double halfHeight = Math.tan(Math.toRadians(Mth.clamp(fieldOfView, 1f, 170f)) / 2) * FRAME_AT;
        double aspect = lens.aspect > 0f
                ? lens.aspect
                : GameFrame.height() == 0 ? 16.0 / 9.0 : GameFrame.width() / (double) GameFrame.height();
        Vec3 centre = at.add(forward.scale(FRAME_AT));
        Vec3 across = right.scale(halfHeight * aspect);
        Vec3 along = up.scale(halfHeight);
        Vec3[] corners = {
            centre.subtract(across).subtract(along),
            centre.add(across).subtract(along),
            centre.add(across).add(along),
            centre.subtract(across).add(along)
        };
        for (int i = 0; i < 4; i++) {
            line(pose, lines, cameraAt, at, corners[i], colour);
            line(pose, lines, cameraAt, corners[i], corners[(i + 1) % 4], colour);
        }
        // which edge is up: a tick over the top one
        Vec3 top = centre.add(along);
        line(pose, lines, cameraAt, top, top.add(along.scale(0.25)), colour);
    }

    private static Vec3 of(Vector3f vector) {
        return new Vec3(vector.x, vector.y, vector.z);
    }

    private static void mark(PoseStack pose, VertexConsumer lines, Vec3 cameraAt, Vec3 at, double half, int colour) {
        LevelRenderer.renderLineBox(
                pose,
                lines,
                new AABB(at.x - half, at.y - half, at.z - half, at.x + half, at.y + half, at.z + half)
                        .move(cameraAt.reverse()),
                (colour >> 16 & 0xFF) / 255f,
                (colour >> 8 & 0xFF) / 255f,
                (colour & 0xFF) / 255f,
                (colour >>> 24) / 255f);
    }

    private static void line(PoseStack pose, VertexConsumer lines, Vec3 cameraAt, Vec3 from, Vec3 to, int colour) {
        Vec3 along = to.subtract(from);
        double length = along.length();
        if (length < 1e-6) {
            return;
        }
        float nx = (float) (along.x / length);
        float ny = (float) (along.y / length);
        float nz = (float) (along.z / length);
        PoseStack.Pose last = pose.last();
        lines.addVertex(last, (float) (from.x - cameraAt.x), (float) (from.y - cameraAt.y), (float)
                        (from.z - cameraAt.z))
                .setColor(colour)
                .setNormal(last, nx, ny, nz);
        lines.addVertex(last, (float) (to.x - cameraAt.x), (float) (to.y - cameraAt.y), (float) (to.z - cameraAt.z))
                .setColor(colour)
                .setNormal(last, nx, ny, nz);
    }
}
