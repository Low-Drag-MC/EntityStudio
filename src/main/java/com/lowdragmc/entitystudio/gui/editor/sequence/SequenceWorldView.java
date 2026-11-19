package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameGizmo;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.ref.WeakReference;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The sequence being edited, drawn into the level and moved there: in free view, the path each slot takes over the
 * sequence's length, a mark at each of its position's keys, where a camera stands and what it frames at the playhead
 * — and, on the slot picked in the timeline, the handles that move and turn it, each drag written as a key at the
 * playhead.
 *
 * <p>So what a number does is seen where it does it: a key's place is a point in the level, the stretch between two
 * keys is a line an eased key bends, and a key is put where its body should be by dragging the body there.
 *
 * <p>Only in free view. Through the sequence's own shots the picture is what a player will see, and nothing is drawn
 * over that.
 *
 * @implNote Unreal's Sequencer in the level viewport: a transform section's 3D trajectory with its keys
 *     ({@code EShow3DTrajectory}), a camera's frustum, and the transform widget on the selected binding with a key set
 *     at the current time when it is moved. The handles are the Game view's ({@link GameGizmo}).
 */
final class SequenceWorldView {

    /** How far apart in time two points of a drawn path are at most, and how many a path has at most. */
    private static final float STEP = 1f / 30f;

    private static final int MOST_POINTS = 600;

    /** Half the side of the mark at a key, in blocks; of the one at the playhead; and of the picked slot's. */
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

    /** How long the line that says which way a body faces is, in blocks. */
    private static final float FACING = 0.7f;

    /** What a slot's path is drawn in: by what kind of slot it is, and for a body by which one. */
    private static final int CAMERA_COLOUR = 0xFFE8C840;

    private static final int LIGHT_COLOUR = 0xFFF2F2F2;
    private static final int[] BODY_COLOURS = {0xFF4FC3F7, 0xFFFF8A65, 0xFF81C784, 0xFFBA68C8, 0xFFFFD54F};

    private static final int PLAYHEAD_COLOUR = 0xFFFFFFFF;

    private final SequenceEditorPreview preview;
    private final Supplier<SequenceTimelineView> timeline;
    private final SequencePoses poses;
    private final GameGizmo gizmo = new GameGizmo();

    /** Which of the gizmo's tools is out: its own, a sequence's slot is moved or turned and nothing else. */
    private final TransformGizmo tools = new TransformGizmo();

    @Nullable
    private SlotPose pose;

    SequenceWorldView(SequenceEditorPreview preview, Supplier<SequenceTimelineView> timeline) {
        this.preview = preview;
        this.timeline = timeline;
        this.poses = new SequencePoses(preview.state().document);
        tools.setMode(TransformGizmo.Mode.TRANSLATE);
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
        gizmo.frame(tools, u, v, 0);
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

    // ---- the handles ----

    TransformGizmo.Mode mode() {
        return tools.getMode();
    }

    void setMode(TransformGizmo.Mode mode) {
        tools.setMode(mode);
    }

    /** The slot the handles are on; null with none. */
    @Nullable
    Slot handled() {
        return pose == null ? null : pose.slot();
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
        Slot slot = isShown() && preview.state().writable ? timeline.get().selectedSlot() : null;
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
     */
    private final class SlotPose implements GameGizmo.Posed {

        private final Slot slot;

        /** Null between drags. */
        @Nullable
        private Vec3 grabbedAt;

        private Vector3f grabbedAtAsGiven = new Vector3f();
        private float grabbedYaw;
        private float grabbedPitch;

        /** The yaw the sequence had it at when grabbed, in the sequence's own numbers: what a turn is added to. */
        private float grabbedLocalYaw;

        private Vec3 nowAt = Vec3.ZERO;

        /** In the level, and not folded into a half turn either way: a drag round and round goes on counting. */
        private float nowYaw;

        private float nowPitch;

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

        private float time() {
            return preview.state().playhead();
        }

        private Vec3 at() {
            SequenceOrigin origin = preview.origin();
            Slot now = slot();
            SequencePoses.Track track = now == null ? null : poses.of(now);
            Vector3f local = track == null ? new Vector3f() : track.position(time());
            return origin == null ? Vec3.ZERO : origin.toLevel(local.x, local.y, local.z);
        }

        private float yaw() {
            SequenceOrigin origin = preview.origin();
            Slot now = slot();
            SequencePoses.Track track = now == null ? null : poses.of(now);
            return (origin == null ? 0f : origin.yaw()) + (track == null ? 0f : track.yaw(time()));
        }

        private float pitch() {
            Slot now = slot();
            SequencePoses.Track track = now == null ? null : poses.of(now);
            return track == null ? 0f : track.pitch(time());
        }

        @Override
        public void grab() {
            grabbedAt = at();
            grabbedAtAsGiven = floats(grabbedAt);
            grabbedYaw = yaw();
            grabbedPitch = pitch();
            Slot now = slot();
            SequencePoses.Track track = now == null ? null : poses.of(now);
            grabbedLocalYaw = track == null ? 0f : track.yaw(time());
            nowAt = grabbedAt;
            nowYaw = grabbedYaw;
            nowPitch = grabbedPitch;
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
            return new Quaternionf().rotationY(-(grabbedAt != null ? nowYaw : yaw()) * Mth.DEG_TO_RAD);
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

        /** The drag's turn since the grab, read off the ring it is on: about up a yaw, about its right a pitch. */
        @Override
        public void rotation(Quaternionf rotation) {
            SequenceOrigin origin = preview.origin();
            Slot now = slot();
            TransformGizmo.Handle ring = gizmo.dragHandle();
            if (grabbedAt == null || origin == null || now == null || !rotation.isFinite()) {
                return;
            }
            Quaternionf turn =
                    new Quaternionf().rotationY(grabbedYaw * Mth.DEG_TO_RAD).mul(rotation);
            if (ring == TransformGizmo.Handle.AXIS_Y) {
                float yaw = Mth.wrapDegrees(grabbedYaw - (float) Math.toDegrees(2 * Math.atan2(turn.y, turn.w)));
                // the short way round from where the drag had it, added on: a ring dragged past half a turn goes on
                float turned = Mth.wrapDegrees(yaw - nowYaw);
                if (Math.abs(turned) < 1e-3f) {
                    return;
                }
                nowYaw += turned;
            } else if (ring == TransformGizmo.Handle.AXIS_X) {
                float pitch =
                        Mth.clamp(grabbedPitch + (float) Math.toDegrees(2 * Math.atan2(turn.x, turn.w)), -90f, 90f);
                if (Math.abs(pitch - nowPitch) < 1e-3f) {
                    return;
                }
                nowPitch = pitch;
            } else {
                return;
            }
            // The yaw it had, and how far it has been turned: never folded into a half turn either way. A facing
            // keyed 0 and then 270 goes three quarters round, and a touch of its second key is not to send it a
            // quarter round the other way.
            preview.state().document.keyFacing(now, time(), grabbedLocalYaw + (nowYaw - grabbedYaw), nowPitch);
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
     * The key whose mark is nearest the picture's {@code u, v}, within a few pixels of it; null for none.
     *
     * @param width  the picture's, in pixels
     * @param height the picture's, in pixels
     */
    @Nullable
    PickedKey keyAt(double u, double v, double width, double height) {
        SequenceOrigin origin = preview.origin();
        if (!isShown() || origin == null) {
            return null;
        }
        PickedKey nearest = null;
        double best = PICK_PIXELS * PICK_PIXELS;
        for (SequencePoses.Track track : poses.all()) {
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
                    nearest = new PickedKey(track.slot(), time);
                }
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

    /** How many slots have a path drawn, and how many keys are marked along them: what a test counts. */
    int[] drawnForTests() {
        int paths = 0;
        int keys = 0;
        if (isShown()) {
            for (SequencePoses.Track track : poses.all()) {
                if (track.placed()) {
                    paths++;
                    keys += track.keys().size();
                }
            }
        }
        return new int[] {paths, keys};
    }

    // ---- drawn into the level ----

    /**
     * The paths, the keys and the cameras' frames of the sequence whose picture is on the screen in free view, into
     * the level.
     *
     * <p>Heavy lines, and through whatever is in front of them: the picture they are looked at in is the game's frame
     * drawn small, where a line of the game's own weight is a hair; and a path that goes behind a wall or under the
     * ground is the one its author most needs to see.
     *
     * @param cameraAt where the frame is drawn from
     */
    public static void drawPaths(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cameraAt) {
        SequenceWorldView view = drawn();
        SequenceOrigin origin = view == null ? null : view.preview.origin();
        if (view == null || origin == null) {
            return;
        }
        RenderType heavy = ESRenderTypes.thickNoDepthLines();
        VertexConsumer lines = buffers.getBuffer(heavy);
        float playhead = view.preview.state().playhead();
        Slot picked = view.timeline.get().selectedSlot();
        int body = 0;
        for (SequencePoses.Track track : view.poses.all()) {
            Slot slot = track.slot();
            int colour =
                    switch (slot.kind) {
                        case CAMERA -> CAMERA_COLOUR;
                        case LIGHT -> LIGHT_COLOUR;
                        default -> BODY_COLOURS[body++ % BODY_COLOURS.length];
                    };
            boolean isPicked = picked != null && picked.id.equals(slot.id);
            // the others fainter: the one being worked on is the one to read
            int faint = (colour & 0x00FFFFFF) | (isPicked || picked == null ? 0xFF000000 : 0x90000000);
            if (track.placed()) {
                path(pose, lines, cameraAt, origin, track, faint);
                for (float time : track.keys()) {
                    Vector3f local = track.position(time);
                    boolean here = Math.abs(time - playhead) < 1e-3f;
                    mark(
                            pose,
                            lines,
                            cameraAt,
                            origin.toLevel(local.x, local.y, local.z),
                            here ? KEY_AT_PLAYHEAD : KEY,
                            here ? PLAYHEAD_COLOUR : faint);
                }
            }
            Vector3f local = track.position(playhead);
            Vec3 at = origin.toLevel(local.x, local.y, local.z);
            float yaw = origin.yaw() + track.yaw(playhead);
            float pitch = track.pitch(playhead);
            if (slot.kind == SequenceBinding.Kind.CAMERA) {
                frame(pose, lines, cameraAt, at, yaw, pitch, view.poses.fieldOfView(slot, playhead, PLAIN_FOV), faint);
            } else if (slot.kind == SequenceBinding.Kind.LIGHT) {
                mark(pose, lines, cameraAt, at, KEY_AT_PLAYHEAD, faint);
            } else {
                // which way a body faces, along the ground from its feet
                Vec3 ahead = at.add(Vec3.directionFromRotation(0f, yaw).scale(FACING));
                line(pose, lines, cameraAt, at.add(0, 0.05, 0), ahead.add(0, 0.05, 0), faint);
            }
        }
        buffers.endBatch(heavy);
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

    /** A camera at {@code at} looking along {@code yaw} and {@code pitch}: its eye, and the frame it sees a little out. */
    private static void frame(
            PoseStack pose,
            VertexConsumer lines,
            Vec3 cameraAt,
            Vec3 at,
            float yaw,
            float pitch,
            float fieldOfView,
            int colour) {
        Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
        Vec3 right = forward.cross(new Vec3(0, 1, 0));
        // looking straight up or down, any level direction is its right: the one its yaw says
        right = right.lengthSqr() < 1e-6 ? Vec3.directionFromRotation(0f, yaw + 90f) : right.normalize();
        Vec3 up = right.cross(forward).normalize();
        double halfHeight = Math.tan(Math.toRadians(Mth.clamp(fieldOfView, 1f, 170f)) / 2) * FRAME_AT;
        double aspect = GameFrame.height() == 0 ? 16.0 / 9.0 : GameFrame.width() / (double) GameFrame.height();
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
