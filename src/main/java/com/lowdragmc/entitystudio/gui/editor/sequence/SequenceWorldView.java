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
 * The slot being worked on, drawn into the level in free view: its path over the sequence, a mark per position key,
 * a camera's frame at the playhead as it really looks, and handles that move / turn it, each drag written as a key at
 * the playhead.
 *
 * <p>Only the picked slot is drawn (every slot at once is unreadable), plus a line to what a picked look-at / focus
 * track aims at. Nothing is drawn through the sequence's own shots: that picture is what a player will see.
 *
 * @implNote Unreal's Sequencer in the level viewport: a transform section's 3D trajectory with keys, for the selection
 *     only ({@code EShow3DTrajectory::EST_OnlyWhenSelected}), a camera frustum, and the transform widget on the
 *     selected binding keying at the current time. The handles are the Game view's ({@link GameGizmo}), their tool and
 *     space the Scene's.
 */
final class SequenceWorldView {

    /** Max time between two drawn path points, and max points per path. */
    private static final float STEP = 1f / 30f;

    private static final int MOST_POINTS = 600;

    /** Half-sides of key marks, in blocks. */
    private static final double KEY = 0.07;

    private static final double KEY_AT_PLAYHEAD = 0.12;

    /** Furthest a drag takes a slot from where it was grabbed, in blocks. */
    private static final double REACH = 64;

    /** In picture pixels. */
    private static final double PICK_PIXELS = 9;

    /** Distance of a camera's drawn frame in front of it, in blocks. */
    private static final float FRAME_AT = 1.2f;

    /** For a camera without its own field-of-view track: the game's default. */
    private static final float PLAIN_FOV = 70f;

    /** Length of a body's facing / a light's direction line, in blocks. */
    private static final float FACING = 0.7f;

    /** Degrees; below this, a roll on an unkeyed roll channel is treated as none and not written. */
    private static final float NO_ROLL = 0.05f;

    private static final int PLAYHEAD_COLOUR = 0xFFFFFFFF;

    private final SequenceEditorPreview preview;
    private final Supplier<SequenceTimelineView> timeline;

    /** The Scene's gizmo, which decides the tool and the handle space. */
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

    /** The view that draws into the level: the one whose picture is on screen, in free view. */
    private static WeakReference<SequenceWorldView> shown = new WeakReference<>(null);

    /** How long a view keeps drawing into the level after its picture was last drawn, in milliseconds. */
    private static final long LINGER = 300;

    private long framed;

    /** Free view, with the sequence laid out in the level. */
    boolean isShown() {
        return preview.isFreeView() && preview.origin() != null;
    }

    /** Called once a frame by the picture as it is drawn. */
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
     * Not a view whose picture has stopped being drawn: a tab behind another stops calling
     * {@link #frame(boolean, double, double)}, and its paths would otherwise stay in the level for the Game view.
     */
    @Nullable
    private static SequenceWorldView drawn() {
        SequenceWorldView view = shown.get();
        return view != null && view.isShown() && Util.getMillis() - view.framed < LINGER ? view : null;
    }

    @Nullable
    private Slot picked() {
        return isShown() ? timeline.get().selectedSlot() : null;
    }

    @Nullable
    private SequenceTarget playing(Slot slot) {
        return preview.target(slot);
    }

    /**
     * Level position at the playhead: from the document's keys, so a drag shows at once; for an unkeyed slot, where
     * what plays it stands. Null when neither keyed nor played.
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
     * Whether a look-at keeps {@code slot} turned, so its keyed facing is not where it faces. A look-at with no target
     * or a target that is gone turns nothing.
     */
    private boolean isKeptTurned(Slot slot) {
        for (Row row : slot.rows) {
            if (row.type == SequenceRowTypes.LOOK_AT && slotNamed(row.text("target")) != null) {
                return true;
            }
        }
        return false;
    }

    /** Null for an empty id or a slot that is gone. */
    @Nullable
    private Slot slotNamed(String id) {
        try {
            return id.isEmpty() ? null : preview.state().document.slot(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    Slot handled() {
        return pose == null ? null : pose.slot();
    }

    /** A body turns in its own space: about up for yaw, about its own right for pitch. */
    boolean handledTurnsAsBody() {
        return pose != null && pose.turnsAsBody();
    }

    /** Kept turned by a look-at, so it has no rotation rings. */
    boolean handledIsKeptTurned() {
        Slot slot = handled();
        return slot != null && isKeptTurned(slot);
    }

    boolean isDragging() {
        return gizmo.isDragging();
    }

    /** Drawn beside the pointer; null between drags. */
    @Nullable
    String readout() {
        return gizmo.isDragging() ? gizmo.readout() : null;
    }

    /** Puts the handles on the picked slot when the sequence is writable and laid out. */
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

    /** @return whether a handle was pressed at the picture's {@code u, v} and its drag begun */
    boolean press(double u, double v) {
        return pose != null && gizmo.press(u, v);
    }

    void release() {
        gizmo.release();
    }

    /** Restores the sequence as it was at press: no key from the drag, and no History step. */
    void cancel() {
        if (pose != null) {
            pose.cancelling = true;
        }
        gizmo.cancel();
    }

    /** Picture {@code u, v}; null with no handles or off screen. */
    @Nullable
    double[] arrowForTests(int axis, double along) {
        return gizmo.arrowForTests(axis, along);
    }

    /** Picture {@code u, v}; null with no handles or off screen. */
    @Nullable
    double[] ringForTests(int axis, double degrees) {
        return gizmo.ringForTests(axis, degrees);
    }

    /**
     * A slot at the playhead as the gizmo holds it: the gizmo works in level space, keys are written in the sequence's
     * own numbers from its origin, as a position key (move) or facing key (turn). One drag is one History step.
     *
     * <p>A body turns as a body does: about up for yaw, about its own right for pitch. A camera or light turns freely,
     * roll included, unless a look-at keeps it turned, in which case it cannot be turned by hand.
     */
    private final class SlotPose implements GameGizmo.Posed {

        private final Slot slot;

        /** Null between drags. */
        @Nullable
        private Vec3 grabbedAt;

        private Vector3f grabbedAtAsGiven = new Vector3f();

        /** Level space, entity convention. */
        private float grabbedYaw;

        private float grabbedPitch;

        /** The keyed yaw at grab time, in the sequence's own numbers: a turn is added to this. */
        private float grabbedLocalYaw;

        private Vec3 nowAt = Vec3.ZERO;

        /** Level space, not folded into a half turn: a drag round and round keeps counting. */
        private float nowYaw;

        private float nowPitch;

        /** Not folded either, as the yaw. */
        private float nowRoll;

        /** The sequence at drag start, and its version to tell whether the drag changed it. */
        @Nullable
        private CompoundTag before;

        private int versionBefore;

        /** On let-go, take back what the drag wrote and record nothing. */
        private boolean cancelling;

        SlotPose(Slot slot) {
            this.slot = slot;
        }

        /** Looked up by id: an undo rebuilds every slot. */
        @Nullable
        Slot slot() {
            return preview.state().document.slot(slot.id);
        }

        /**
         * A drag keys at the playhead as it was at grab time. Keyed at a moving playhead (playing, a transport key
         * mid-drag), a drag would leave a key at every frame along the way.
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
                // restore the snapshot: the gizmo's own cancel wrote a key at the old place, which is not "no key"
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
                // pitch left out: the rings are drawn in this frame, and the yaw ring has to stay level
                return new Quaternionf().rotationY(-yaw * Mth.DEG_TO_RAD);
            }
            return Orientation.toQuaternion(yaw, held ? nowPitch : pitch(), held ? nowRoll : roll(), new Quaternionf());
        }

        /** Applied as an offset from the grab, in doubles, so axes the drag did not move stay exact. */
        @Override
        public void position(Vector3f position) {
            SequenceOrigin origin = preview.origin();
            Slot now = slot();
            if (grabbedAt == null || origin == null || now == null || !position.isFinite()) {
                return;
            }
            Vec3 offset = new Vec3(
                    position.x - grabbedAtAsGiven.x, position.y - grabbedAtAsGiven.y, position.z - grabbedAtAsGiven.z);
            // toward the horizon a handle meets its plane or line ever further out: clamp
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
            // Keyed yaw plus how far it was turned, never folded into a half turn: a facing keyed 0 then 270 goes three
            // quarters round, and touching the second key must not send it a quarter round the other way.
            SequenceDocument document = preview.state().document;
            document.keyFacing(now, time(), grabbedLocalYaw + (nowYaw - grabbedYaw), nowPitch);
            if (!turnsAsBody()) {
                SequencePoses.Track track = poses.of(now);
                // don't key a roll that was never keyed or given: a pure yaw turn comes back with a rounding-error roll
                if (track != null && track.rolled() || Math.abs(nowRoll) > NO_ROLL) {
                    document.keyRoll(now, time(), nowRoll);
                }
            }
        }

        /**
         * A body's turn since the grab, read off the dragged ring (yaw about up, pitch about its right), not off where
         * the front points: past a quarter turn about a level axis the front flips over and that yaw jumps half a turn.
         *
         * @return whether it turned at all
         */
        private boolean turnAsBody(Quaternionf rotation) {
            TransformGizmo.Handle ring = gizmo.dragHandle();
            Quaternionf turn =
                    new Quaternionf().rotationY(grabbedYaw * Mth.DEG_TO_RAD).mul(rotation);
            if (ring == TransformGizmo.Handle.AXIS_Y) {
                float yaw = Mth.wrapDegrees(grabbedYaw - (float) Math.toDegrees(2 * Math.atan2(turn.y, turn.w)));
                // add the short way round from the last value, so a ring dragged past half a turn keeps going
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
         * A camera or light turned any way: yaw, pitch and roll of the given rotation, yaw and roll each added the
         * short way round from their last values.
         *
         * @return whether it turned at all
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

    /** A position key picked in the picture. */
    record PickedKey(Slot slot, float time) {}

    /**
     * The picked slot's key whose mark is nearest the picture's {@code u, v}, within {@link #PICK_PIXELS}; null for
     * none.
     *
     * @param width  of the picture, in pixels
     * @param height of the picture, in pixels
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

    /** Picture {@code u, v}; null off screen. */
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
     * What was drawn in the level: the slot's name (empty for none), key marks along its path, and whether a line was
     * drawn to what a picked look-at / focus track aims at.
     */
    record Drawn(String slot, int keys, boolean aimed) {}

    private static final Drawn NOTHING = new Drawn("", 0, false);

    /** Level draw pass counter; {@link #drawnPass} says whether {@link #drawnLast} is from the latest pass. */
    private static int passes;

    private int drawnPass = -1;
    private Drawn drawnLast = NOTHING;

    /** Recorded as the last pass drew it, not worked out from what is picked. */
    Drawn drawnForTests() {
        return drawnPass == passes ? drawnLast : NOTHING;
    }

    /** The drawn camera frame's level yaw, pitch and roll; null when not drawn. */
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

    private final CameraView lens = new CameraView();

    /**
     * The camera lens as the playback last had it, and whose it was: drawn while an edit's new playback has not
     * arrived yet (a fifth of a second or more during an edit, with a frame or two of nothing playing at all).
     */
    private final CameraView played = new CameraView();

    @Nullable
    private UUID playedOf;

    /**
     * The lens of the camera in {@code slot} at the playhead.
     *
     * <p>Its rotation is read from keys, like its position, so a dragged ring turns the frame at once rather than when
     * playback catches up. Except when a look-at keeps it turned: the keys then say nothing of where it looks, so the
     * played rotation is drawn.
     *
     * <p>Field of view and aspect come from playback (several properties combine into them: field of view or focal
     * length, film width and height); from keys only when nothing was ever played.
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
            // the camera's own lens roll property adds to the transform's roll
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

    private record Aim(Vec3 at, int colour) {}

    /**
     * Where the picked look-at / focus track of {@code slot} aims: the target point as played, or where the sequence
     * keys the target slot when nothing plays it. Null for any other row or a target that is nowhere.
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
     * The picked slot's path, keys and (for a camera) frame, for the sequence whose picture is on screen in free view.
     *
     * <p>Heavy lines drawn through walls: the picture is the game frame drawn small, where a normal-weight line is a
     * hair, and a path behind a wall or underground is the one its author most needs to see.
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
                line(
                        pose,
                        lines,
                        cameraAt,
                        at,
                        at.add(Vec3.directionFromRotation(pitch, yaw).scale(FACING)),
                        colour);
            } else {
                // a body's facing along the ground; its real yaw when a look-at turns it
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

    /** Drawn after the level, over it, as the Game view's handles are. */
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

    /** Lines from the eye to the frame corners {@link #FRAME_AT} ahead, and the frame itself. */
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
        // a tick over the top edge shows which way is up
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
