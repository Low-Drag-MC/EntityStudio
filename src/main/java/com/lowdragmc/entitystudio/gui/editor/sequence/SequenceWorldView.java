package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameFrame;
import com.lowdragmc.entitystudio.client.simulation.GameGizmo;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigControlChannels;
import com.lowdragmc.entitystudio.core.controlrig.RigShapeLibrary;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.gui.editor.prefab.LightGizmo;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceCamera;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTarget;
import com.lowdragmc.entitystudio.runtime.sequence.track.ControlRigTrack;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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
 *     space the editor's.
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

    /** Length of a body's facing line, in blocks. */
    private static final float FACING = 0.7f;

    private static final int PLAYHEAD_COLOUR = 0xFFFFFFFF;

    private final SequenceEditorPreview preview;
    private final Supplier<SequenceTimelineView> timeline;

    /** The editor's gizmo tools, as the Game view's: they decide the tool and the handle space. */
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

    /**
     * Called once a frame by the picture as it is drawn.
     *
     * @param flying the right button is held over the picture, and the view flown
     */
    void frame(boolean pictureShown, double u, double v, boolean flying) {
        if (pictureShown && isShown()) {
            shown = new WeakReference<>(this);
            framed = Util.getMillis();
        } else if (shown.get() == this) {
            shown = new WeakReference<>(null);
        }
        pilot(flying);
        aim();
        if (keyDrag != null && pictureShown) {
            keyDrag.to(u, v);
        }
        gizmo.frame(tools.get(), u, v, 0);
    }

    /** The sequence as the flight under way began, which makes one History step of it; null between flights. */
    @Nullable
    private CompoundTag flightBefore;

    private int flightVersion;

    private float flightTime;

    /** The view as it was last keyed from: a view held still keys nothing. */
    private Vec3 flownAt = Vec3.ZERO;

    private float flownYaw;
    private float flownPitch;

    /**
     * The camera or light the view is flown as ({@link SequenceEditorPreview#piloted}). While the right button flies
     * the view, it is keyed at the playhead where the view is, the whole flight one History step; between flights the
     * view is put where its keys have it at the playhead, so a scrub or an undo is looked at through it.
     *
     * @implNote Unreal's Sequencer locking the viewport to a camera with auto-key on. Unlike there, only where the
     *     camera is and which way it looks: the view is the fly camera's, with the game's field of view and no roll,
     *     and the camera's own lens is seen through the shots.
     */
    private void pilot(boolean flying) {
        Slot slot = preview.piloted();
        if (slot == null || !preview.state().writable || !preview.isFlying()) {
            // not flying it, or the flight is somebody else's for now (the Game view's Edit Mode)
            endFlight();
            return;
        }
        if (flying) {
            if (flightBefore == null) {
                flightBefore = preview.state().document.snapshot();
                flightVersion = preview.state().document.version();
                flightTime = preview.state().playhead();
                flownFrom();
            }
            // Keyed at the playhead as the flight began, and held: the transport's keys still work with the right
            // button down, and keyed at a playhead that plays on, a flight would leave a key at every moment it passes
            preview.pause();
            boolean moved = FreeCamera.position().distanceToSqr(flownAt) > 1e-8
                    || Math.abs(Mth.wrapDegrees(FreeCamera.yaw() - flownYaw)) > 1e-3f
                    || Math.abs(FreeCamera.pitch() - flownPitch) > 1e-3f;
            // one that could not be keyed (nowhere laid out yet) is tried again the next frame
            if (moved && preview.keyFromView(slot, flightTime)) {
                flownFrom();
            }
            return;
        }
        endFlight();
        Vec3 at = standing(slot);
        // Not while something is dragged: the pointer's ray is from the view, and a view that moves with what the drag
        // moves (a body it follows) would take the drag along with it
        if (at == null || isDragging()) {
            return;
        }
        CameraView keyed = lens(slot);
        // played, the camera itself is followed, each frame; held, its keys at the playhead, which a drag shows at once
        boolean live = preview.state().isPlaying() && slot.id.equals(playedOf) && playing(slot) != null;
        Vector3f angles = CameraView.lensAngles(live ? played.rotation : keyed.rotation, new Vector3f());
        FreeCamera.put(
                live ? new Vec3(played.position.x, played.position.y, played.position.z) : at, angles.x, angles.y);
    }

    /** The view is {@code slot}'s own: what is drawn at where it stands would be drawn in the eye. */
    private boolean isFlown(Slot slot) {
        Slot flown = preview.piloted();
        return flown != null && flown.id.equals(slot.id) && preview.isFlying();
    }

    private void flownFrom() {
        flownAt = FreeCamera.position();
        flownYaw = FreeCamera.yaw();
        flownPitch = FreeCamera.pitch();
    }

    private void endFlight() {
        CompoundTag before = flightBefore;
        flightBefore = null;
        SequenceDocument document = preview.state().document;
        if (before == null || document.version() == flightVersion) {
            return;
        }
        SequenceTimelineView rows = timeline.get();
        CompoundTag after = document.snapshot();
        rows.pushApplied(
                "es.sequence.edit.key_from_view",
                () -> SequenceSettingsRowEditor.restore(rows, document, after),
                () -> SequenceSettingsRowEditor.restore(rows, document, before));
        rows.requestRebuild();
    }

    /**
     * Not a view whose picture has stopped being drawn: a tab behind another stops calling {@link #frame}, and its
     * paths would otherwise stay in the level for the Game view.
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
        SequenceOrigin origin = frame(slot);
        SequencePoses.Track track = poses.of(slot);
        if (origin == null) {
            return null;
        }
        if (track != null && track.placed()) {
            Vector3f local = track.position(preview.state().playhead());
            return origin.toLevel(local.x, local.y, local.z);
        }
        if (preview.followedBy(slot) != null) {
            // following something with no keys of its own: on it
            return origin.position();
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

    /**
     * What {@code slot}'s keys are measured from at the playhead ({@link SequenceEditorPreview#frameOf}). The whole of
     * its path is drawn from this one frame, as its handles are: where the keys are from where what it follows is
     * now, not where that was as each key was passed.
     */
    @Nullable
    private SequenceOrigin frame(Slot slot) {
        return preview.frameOf(slot);
    }

    /**
     * The level rotation {@code slot}'s keys turn it to at the playhead, a body's (+Z its front): what it is measured
     * from, turned by what is keyed.
     */
    private Quaternionf keyedTurn(Slot slot) {
        SequenceOrigin origin = frame(slot);
        SequencePoses.Track track = poses.of(slot);
        float playhead = preview.state().playhead();
        return SequencePoses.turned(
                origin == null ? SequenceOrigin.LEVEL : origin,
                track == null ? 0f : track.yaw(playhead),
                track == null ? 0f : track.pitch(playhead),
                track == null ? 0f : track.roll(playhead));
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

    boolean originHandled() {
        return originPose != null;
    }

    /** The control the handles are on, by name; null when they are on none. */
    @Nullable
    String handledControl() {
        return controlPose == null || !gizmo.hasTarget() ? null : controlPose.name;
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

    /** A handle, or a key by its mark. */
    boolean isDragging() {
        return gizmo.isDragging() || keyDrag != null;
    }

    /** Drawn beside the pointer; null between drags. */
    @Nullable
    String readout() {
        if (keyDrag != null) {
            Vector3f at = keyDrag.now;
            return at == null ? null : String.format(Locale.ROOT, "%.2f, %.2f, %.2f", at.x, at.y, at.z);
        }
        return gizmo.isDragging() ? gizmo.readout() : null;
    }

    /**
     * Puts the handles on the picked slot when the sequence is writable and laid out; with the sequence's own row picked
     * instead, on its origin (doc 69 §32) — the tab's to move outside a preview scene, the sequence's in one.
     */
    private void aim() {
        if (gizmo.isDragging()) {
            return;
        }
        Slot slot = preview.state().writable ? picked() : null;
        if (slot != null && isFlown(slot)) {
            // its handles would be in the eye
            slot = null;
        }
        // a control picked, of the picked object: the handles are on it, while its rig is playing
        SequenceTimelineView.PickedControl control =
                slot == null ? null : timeline.get().pickedControl();
        if (control != null) {
            pose = null;
            originPose = null;
            if (controlPose == null || !controlPose.is(control)) {
                controlPose = new ControlPose(control);
            }
            gizmo.aimAt(controlPose.live() ? controlPose : null);
            return;
        }
        controlPose = null;
        boolean onOrigin = slot == null
                && isShown()
                && timeline.get().originPicked()
                && preview.mayMoveOrigin()
                && preview.layoutOrigin() != null;
        if (onOrigin) {
            pose = null;
            if (originPose == null) {
                originPose = new OriginPose();
                gizmo.aimAt(originPose);
            }
            return;
        }
        originPose = null;
        if (slot == null) {
            pose = null;
            gizmo.aimAt((GameGizmo.Posed) null);
        } else if (pose == null || !pose.slot.id.equals(slot.id)) {
            pose = new SlotPose(slot);
            gizmo.aimAt(pose);
        }
    }

    @Nullable
    private OriginPose originPose;

    /** @return whether a handle was pressed at the picture's {@code u, v} and its drag begun */
    boolean press(double u, double v) {
        return (pose != null || originPose != null || controlPose != null) && gizmo.press(u, v);
    }

    void release() {
        gizmo.release();
        endKeyDrag(false);
    }

    /** Restores the sequence as it was at press: no key from the drag, and no History step. */
    void cancel() {
        if (pose != null) {
            pose.cancelling = true;
        }
        if (originPose != null) {
            originPose.cancelling = true;
        }
        if (controlPose != null) {
            controlPose.cancelling = true;
        }
        gizmo.cancel();
        endKeyDrag(true);
    }

    // ------------------------------------------------------------------------------------------- rig controls

    @Nullable
    private ControlPose controlPose;

    /** The picked one's colour among the shapes of its rig's controls. */
    private static final int CONTROL_PICKED = 0xFFFFFFFF;

    /** Each shape line of each control of the picked object's rigs playing now, in the level. */
    private interface ControlLines {
        void line(Row track, String control, Vector3f from, Vector3f to, int colour);
    }

    private void eachControlLine(Slot slot, ControlLines each) {
        SequencePlayer player = preview.playback();
        if (player == null) {
            return;
        }
        Trs scratch = new Trs();
        Trs world = new Trs();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        // the row worked on last: drawn over the others, and the one a click on shapes lying on each other takes
        Row worked = timeline.get().pickedRig();
        List<Row> rows = new ArrayList<>();
        for (Row row : slot.rows) {
            if (row.type == SequenceRowTypes.CONTROL_RIG && row != worked) {
                rows.add(row);
            }
        }
        if (worked != null && slot.rows.contains(worked)) {
            rows.add(worked);
        }
        for (Row row : rows) {
            ControlRigTrack.Playing playing = SequenceControlRigs.playingOf(player, slot, row);
            ControlRig rig = playing == null ? null : playing.rig();
            if (rig == null) {
                continue;
            }
            // read with the frame's poses joined: an element works its transforms out as it is asked
            ESAnimParallel.await();
            RigHierarchy hierarchy = rig.hierarchy();
            for (int i = 0; i < hierarchy.size(); i++) {
                if (!(hierarchy.get(i) instanceof RigControlElement control)
                        || !control.settings().isAnimatable()
                        || !control.settings().isVisible()) {
                    continue;
                }
                hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, scratch);
                rig.context().toWorld(scratch, world);
                int colour = control.settings().shapeColor | 0xFF000000;
                float[] lines =
                        RigShapeLibrary.get(control.settings().shapeName).lines();
                for (int at = 0; at + 5 < lines.length; at += 6) {
                    world.transformPosition(from.set(lines[at], lines[at + 1], lines[at + 2]));
                    world.transformPosition(to.set(lines[at + 3], lines[at + 4], lines[at + 5]));
                    each.line(row, control.key().name(), from, to, colour);
                }
            }
        }
    }

    /** The shapes of the picked object's controls, the one being worked on in white. */
    private void drawControls(PoseStack pose, VertexConsumer lines, Vec3 cameraAt, Slot slot) {
        SequenceTimelineView.PickedControl picked = timeline.get().pickedControl();
        eachControlLine(slot, (track, control, from, to, colour) -> {
            boolean it = picked != null
                    && picked.track() == track
                    && picked.control().label.equals(control);
            line(pose, lines, cameraAt, of(from), of(to), it ? CONTROL_PICKED : colour);
        });
    }

    /**
     * A control's shape under the pointer: its row is picked, and the handles go to it. The nearest within a few
     * pixels of a line of a shape.
     *
     * @param width  of the picture, in pixels
     * @param height of the picture, in pixels
     * @return whether one was there
     */
    boolean pickControl(double u, double v, double width, double height) {
        Slot slot = picked();
        if (slot == null) {
            return false;
        }
        double[] best = {PICK_PIXELS};
        Row[] track = {null};
        String[] name = {null};
        eachControlLine(slot, (row, control, from, to, colour) -> {
            double[] a = GameSelection.toPicture(of(from));
            double[] b = GameSelection.toPicture(of(to));
            if (a == null || b == null) {
                return;
            }
            double off = pixelsOff(u * width, v * height, a[0] * width, a[1] * height, b[0] * width, b[1] * height);
            // a later row (the one worked on is last) takes a shape lying on an earlier's
            if (off <= best[0]) {
                best[0] = off;
                track[0] = row;
                name[0] = control;
            }
        });
        if (track[0] == null) {
            return false;
        }
        for (Row child : track[0].children) {
            if (child.type instanceof SequenceRowTypes.RigControlRow && child.label.equals(name[0])) {
                timeline.get().selectControl(slot, track[0], child);
                return true;
            }
        }
        // a control the editor could not list before it played (a role nobody stands in for): its row, made now
        ControlRigTrack.Playing playing = SequenceControlRigs.playingOf(preview.playback(), slot, track[0]);
        ControlRig rig = playing == null ? null : playing.rig();
        RigControlElement element = rig == null ? null : rig.hierarchy().findControl(name[0]);
        if (element == null || !preview.state().writable) {
            return false;
        }
        Row made = SequenceRowTypes.rigControl(element.settings().controlType, name[0]);
        made.document = preview.state().document;
        track[0].children.add(made);
        timeline.get().requestRebuild();
        timeline.get().selectControl(slot, track[0], made);
        return true;
    }

    /** Picture {@code u, v} of the middle of a line of the shape of the picked object's control; null for none. */
    @Nullable
    double[] controlForTests(String name) {
        Slot slot = picked();
        double[][] found = {null};
        if (slot != null) {
            eachControlLine(slot, (track, control, from, to, colour) -> {
                if (found[0] == null && control.equals(name)) {
                    found[0] = GameSelection.toPicture(
                            of(new Vector3f(from).add(to).mul(0.5f)));
                }
            });
        }
        return found[0];
    }

    /** How far the point {@code (x, y)} is from the segment {@code a b}. */
    private static double pixelsOff(double x, double y, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double length = dx * dx + dy * dy;
        double t = length < 1e-12 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / length));
        return Math.hypot(x - (ax + t * dx), y - (ay + t * dy));
    }

    /**
     * A rig's control as the gizmo holds it: where the playing rig has it, and dragged, held there by its track
     * ({@link ControlRigTrack.Playing#hold}) and keyed at the playhead when let go of, the whole drag one step of
     * History. On a row whose keys are added to the animation, what is held and keyed is the change from what the
     * animation gives it.
     *
     * @implNote Unreal's Sequencer with a Control Rig track's control selected in the viewport: the transform widget on
     *     the control, auto-key on release.
     */
    private final class ControlPose implements GameGizmo.Posed {

        private final UUID slot;
        private final Row track;
        private final String name;
        private final Trs scratch = new Trs();
        private final Trs world = new Trs();

        @Nullable
        private CompoundTag before;

        private int versionBefore;
        private float grabbedTime;

        /** What the animation gives the control, for a row whose keys are added to it; null otherwise. */
        @Nullable
        private float[] base;

        @Nullable
        private float[] held;

        boolean cancelling;

        ControlPose(SequenceTimelineView.PickedControl control) {
            this.slot = control.slot().id;
            this.track = control.track();
            this.name = control.control().label;
        }

        boolean is(SequenceTimelineView.PickedControl control) {
            return control.slot().id.equals(slot)
                    && control.track() == track
                    && control.control().label.equals(name);
        }

        @Nullable
        private SequenceTimelineView.PickedControl picked() {
            SequenceTimelineView.PickedControl now = timeline.get().pickedControl();
            return now != null && is(now) ? now : null;
        }

        @Nullable
        private ControlRigTrack.Playing playing() {
            SequenceTimelineView.PickedControl now = picked();
            return now == null ? null : SequenceControlRigs.playingOf(preview.playback(), now.slot(), now.track());
        }

        @Nullable
        private ControlRig rig() {
            ControlRigTrack.Playing playing = playing();
            return playing == null ? null : playing.rig();
        }

        @Nullable
        private RigControlElement element(@Nullable ControlRig rig) {
            return rig == null ? null : rig.hierarchy().findControl(name);
        }

        boolean live() {
            return element(rig()) != null;
        }

        @Nullable
        private Trs now() {
            if (before != null && held != null) {
                // dragged: where the handle put it, which the rig shows only from the next frame
                return heldAt;
            }
            ControlRig rig = rig();
            RigControlElement element = element(rig);
            if (element == null) {
                return null;
            }
            ESAnimParallel.await();
            rig.hierarchy().getGlobalTransform(element, scratch);
            return rig.context().toWorld(scratch, world);
        }

        /** Where the drag last put it, in the level. */
        private final Trs heldAt = new Trs();

        private RigControlType type() {
            RigControlElement element = element(rig());
            return element == null ? RigControlType.FLOAT : element.settings().controlType;
        }

        @Override
        public boolean turnsAsBody() {
            return false;
        }

        @Override
        public boolean turns() {
            return switch (type()) {
                case ROTATOR, TRANSFORM, TRANSFORM_NO_SCALE, EULER_TRANSFORM -> true;
                default -> false;
            };
        }

        @Override
        public boolean moves() {
            return switch (type()) {
                case POSITION, TRANSFORM, TRANSFORM_NO_SCALE, EULER_TRANSFORM -> true;
                default -> false;
            };
        }

        @Override
        public void grab() {
            preview.pause();
            grabbedTime = preview.state().playhead();
            before = preview.state().document.snapshot();
            versionBefore = preview.state().document.version();
            cancelling = false;
            held = null;
            base = null;
            SequenceTimelineView.PickedControl control = picked();
            ControlRig rig = rig();
            RigControlElement element = element(rig);
            if (control != null && element != null && SequenceControlRigs.adds(control.track())) {
                float[] now = SequenceControlRigs.channelsOf(rig, element);
                float[] keyed = SequenceControlRigs.keyedAt(control.control(), grabbedTime);
                base = new float[now.length];
                for (int i = 0; i < now.length; i++) {
                    float added = i < keyed.length ? keyed[i] : 0f;
                    base[i] = scales(element.settings().controlType, i)
                            ? now[i] / (Math.abs(added) < 1e-6f ? 1f : added)
                            : now[i] - added;
                }
            }
        }

        private static boolean scales(RigControlType type, int channel) {
            return type == RigControlType.SCALE_FLOAT
                    || RigControlChannels.part(type, channel) == RigControlChannels.Part.SCALE;
        }

        /** The control put where the handle has it, and held there till it is keyed. */
        private void write(Trs inWorld) {
            ESAnimParallel.await();
            ControlRigTrack.Playing playing = playing();
            ControlRig rig = playing == null ? null : playing.rig();
            RigControlElement element = element(rig);
            if (element == null || before == null) {
                return;
            }
            // the rig works the control's value out from the place: what it holds after is what is keyed. Put back at
            // once: the hold moves it from the next frame, and a component's rig keeps what it held before the
            // sequence, to be given back
            RigControlValue kept = rig.getControlValue(element, new RigControlValue());
            rig.setControlGlobalTransform(element, rig.context().toRig(inWorld, new Trs()), null);
            float[] value = SequenceControlRigs.channelsOf(rig, element);
            // where it went, its limits had: what the handles show till the rig has it
            rig.context().toWorld(rig.hierarchy().getGlobalTransform(element, scratch), heldAt);
            rig.setControlValue(element, kept, null);
            if (base != null) {
                for (int i = 0; i < value.length && i < base.length; i++) {
                    value[i] = scales(element.settings().controlType, i)
                            ? value[i] / (Math.abs(base[i]) < 1e-6f ? 1f : base[i])
                            : value[i] - base[i];
                }
            }
            held = value;
            playing.hold(name, value);
        }

        @Override
        public void letGo() {
            CompoundTag was = before;
            before = null;
            ControlRigTrack.Playing playing = playing();
            SequenceTimelineView.PickedControl control = picked();
            if (was == null) {
                return;
            }
            if (cancelling || held == null || control == null) {
                if (playing != null) {
                    playing.hold(name, null);
                }
                cancelling = false;
                return;
            }
            SequenceDocument document = preview.state().document;
            SequenceControlRigs.key(document, control.control(), grabbedTime, held);
            if (document.version() == versionBefore) {
                if (playing != null) {
                    playing.hold(name, null);
                }
                return;
            }
            // held on till the playing made from the keyed sequence takes this one's place: let go of now, the old keys
            // would show for the frames between
            SequenceTimelineView rows = timeline.get();
            CompoundTag after = document.snapshot();
            rows.pushApplied(
                    "es.sequence.edit.key_control",
                    () -> SequenceSettingsRowEditor.restore(rows, document, after),
                    () -> SequenceSettingsRowEditor.restore(rows, document, was));
            rows.requestRebuild();
        }

        @Override
        public Vector3f position() {
            Trs at = now();
            return at == null ? new Vector3f() : new Vector3f(at.translation);
        }

        @Override
        public Quaternionf rotation() {
            Trs at = now();
            return at == null ? new Quaternionf() : new Quaternionf(at.rotation);
        }

        @Override
        public void position(Vector3f position) {
            Trs at = now();
            if (at != null && moves()) {
                Trs moved = new Trs().set(at);
                moved.translation.set(position);
                write(moved);
            }
        }

        @Override
        public void rotation(Quaternionf rotation) {
            Trs at = now();
            if (at != null && turns()) {
                Trs turned = new Trs().set(at);
                turned.rotation.set(rotation);
                write(turned);
            }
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
            Trs at = now();
            return at == null ? new Vector3f(1f) : new Vector3f(at.scale);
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

    /**
     * The preview's origin as the gizmo holds it (doc 69 §32): moved, and turned about up as a body is. In a preview
     * scene it is the sequence's, the whole drag one step of History; elsewhere the tab's, as Here is.
     */
    private final class OriginPose implements GameGizmo.Posed {

        /** Null between drags. */
        @Nullable
        private Vec3 grabbedAt;

        private Vector3f grabbedAtAsGiven = new Vector3f();
        private Vec3 nowAt = Vec3.ZERO;
        private float grabbedYaw;
        private float nowYaw;

        /** The sequence at drag start and its version; and the tab's place, for one cancelled outside a scene. */
        @Nullable
        private CompoundTag before;

        private int versionBefore;

        @Nullable
        private SequencePreviews.Placed placeBefore;

        private boolean cancelling;

        private SequenceOrigin origin() {
            SequenceOrigin origin = preview.layoutOrigin();
            return origin == null ? SequenceOrigin.LEVEL : origin;
        }

        @Override
        public boolean turnsAsBody() {
            return true;
        }

        @Override
        public boolean turns() {
            return true;
        }

        @Override
        public void grab() {
            SequenceOrigin origin = origin();
            grabbedAt = origin.position();
            grabbedAtAsGiven = floats(grabbedAt);
            nowAt = grabbedAt;
            grabbedYaw = origin.yaw();
            nowYaw = grabbedYaw;
            cancelling = false;
            before = preview.state().document.snapshot();
            versionBefore = preview.state().document.version();
            placeBefore = preview.place();
        }

        @Override
        public void letGo() {
            if (grabbedAt == null) {
                return;
            }
            grabbedAt = null;
            boolean undone = cancelling;
            cancelling = false;
            CompoundTag was = before;
            before = null;
            if (!preview.inScene()) {
                if (undone) {
                    if (placeBefore == null) {
                        preview.layOutInFront();
                    } else {
                        preview.moveOrigin(placeBefore.at(), placeBefore.yaw());
                    }
                }
                return;
            }
            SequenceDocument document = preview.state().document;
            if (was == null || document.version() == versionBefore) {
                return;
            }
            SequenceTimelineView rows = timeline.get();
            // restoring rebuilds the rows and drops what is picked; the origin's handles stay where they were
            if (undone) {
                SequenceSettingsRowEditor.restore(rows, document, was);
                rows.pickOrigin();
                return;
            }
            CompoundTag after = document.snapshot();
            rows.pushApplied(
                    "es.sequence.edit.preview_origin",
                    () -> {
                        SequenceSettingsRowEditor.restore(rows, document, after);
                        rows.pickOrigin();
                    },
                    () -> {
                        SequenceSettingsRowEditor.restore(rows, document, was);
                        rows.pickOrigin();
                    });
        }

        @Override
        public Vector3f position() {
            return floats(grabbedAt != null ? nowAt : origin().position());
        }

        @Override
        public Quaternionf rotation() {
            return new Quaternionf().rotationY(-(grabbedAt != null ? nowYaw : origin().yaw()) * Mth.DEG_TO_RAD);
        }

        @Override
        public void position(Vector3f position) {
            if (grabbedAt == null || !position.isFinite()) {
                return;
            }
            Vec3 offset = new Vec3(
                    position.x - grabbedAtAsGiven.x, position.y - grabbedAtAsGiven.y, position.z - grabbedAtAsGiven.z);
            if (offset.lengthSqr() > REACH * REACH) {
                offset = offset.normalize().scale(REACH);
            }
            Vec3 to = grabbedAt.add(offset);
            if (to.distanceToSqr(nowAt) < 1e-8) {
                return;
            }
            nowAt = to;
            preview.moveOrigin(nowAt, nowYaw);
        }

        /** About up only: the ring dragged is read, as a body's yaw ring is. */
        @Override
        public void rotation(Quaternionf rotation) {
            if (grabbedAt == null || !rotation.isFinite() || gizmo.dragHandle() != TransformGizmo.Handle.AXIS_Y) {
                return;
            }
            Quaternionf turn =
                    new Quaternionf().rotationY(grabbedYaw * Mth.DEG_TO_RAD).mul(rotation);
            float yaw = Mth.wrapDegrees(grabbedYaw - (float) Math.toDegrees(2 * Math.atan2(turn.y, turn.w)));
            float turned = Mth.wrapDegrees(yaw - nowYaw);
            if (Math.abs(turned) < 1e-3f) {
                return;
            }
            nowYaw += turned;
            preview.moveOrigin(nowAt, nowYaw);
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

    private void endKeyDrag(boolean undone) {
        KeyDrag drag = keyDrag;
        keyDrag = null;
        if (drag != null) {
            drag.end(undone);
        }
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

        /** A body's level yaw at the grab and now: its yaw ring is level, and read off in the level. */
        private float grabbedYaw;

        private float levelYaw;

        private float grabbedPitch;

        private Vec3 nowAt = Vec3.ZERO;

        /**
         * What the drag has the slot keyed to, in the slot's own numbers (from what its keys are measured from). Yaw
         * and roll are not folded into a half turn: a drag round and round keeps counting.
         */
        private float nowYaw;

        private float nowPitch;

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

        /** The level yaw of where its keys have it heading, whatever they are measured from. */
        private float yaw() {
            Slot now = slot();
            SequenceOrigin origin = now == null ? preview.origin() : frame(now);
            return Orientation.yawPitchRollOf(
                            SequencePoses.turned(origin == null ? SequenceOrigin.LEVEL : origin, localYaw(), 0f, 0f),
                            new Vector3f())
                    .x;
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
            levelYaw = grabbedYaw;
            grabbedPitch = pitch();
            nowAt = grabbedAt;
            nowYaw = localYaw();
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
            if (turnsAsBody()) {
                // pitch left out: the rings are drawn in this frame, and the yaw ring has to stay level
                return new Quaternionf().rotationY(-(held ? levelYaw : yaw()) * Mth.DEG_TO_RAD);
            }
            Slot now = slot();
            SequenceOrigin origin = now == null ? null : frame(now);
            return SequencePoses.turned(
                    origin == null ? SequenceOrigin.LEVEL : origin,
                    held ? nowYaw : localYaw(),
                    held ? nowPitch : pitch(),
                    held ? nowRoll : roll());
        }

        /** Applied as an offset from the grab, in doubles, so axes the drag did not move stay exact. */
        @Override
        public void position(Vector3f position) {
            Slot now = slot();
            SequenceOrigin origin = now == null ? null : frame(now);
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
            Slot now = slot();
            SequenceOrigin origin = now == null ? null : frame(now);
            if (grabbedAt == null || origin == null || now == null || !rotation.isFinite()) {
                return;
            }
            if (turnsAsBody() ? !turnAsBody(rotation) : !turnFreely(origin, rotation)) {
                return;
            }
            // Keyed yaw plus how far it was turned, never folded into a half turn: a facing keyed 0 then 270 goes three
            // quarters round, and touching the second key must not send it a quarter round the other way.
            SequenceDocument document = preview.state().document;
            document.keyFacing(now, time(), nowYaw, nowPitch);
            if (!turnsAsBody()) {
                SequencePoses.Track track = poses.of(now);
                // don't key a roll that was never keyed or given: a pure yaw turn comes back with a rounding-error roll
                if (track != null && track.rolled() || Math.abs(nowRoll) > SequencePoses.NO_ROLL) {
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
                float turned = Mth.wrapDegrees(yaw - levelYaw);
                if (Math.abs(turned) < 1e-3f) {
                    return false;
                }
                levelYaw += turned;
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
         * A camera or light turned any way: yaw, pitch and roll of the given rotation as {@code origin} has it (what
         * the slot's keys are measured from), yaw and roll each added the short way round from their last values.
         *
         * @return whether it turned at all
         */
        private boolean turnFreely(SequenceOrigin origin, Quaternionf rotation) {
            Vector3f angles = Orientation.yawPitchRollOf(origin.fromLevel(rotation, new Quaternionf()), new Vector3f());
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
        Slot slot = picked();
        SequenceOrigin origin = slot == null ? null : frame(slot);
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

    /** How far the pointer goes from where it pressed a key's mark before the key is dragged: nearer is a click. */
    private static final double DRAG_PIXELS = 3;

    @Nullable
    private KeyDrag keyDrag;

    /**
     * A position key dragged by its mark on the path, in the plane through the mark that faces the view. One drag is
     * one History step, and the right button puts the key back.
     *
     * <p>Written as an offset from where it was keyed, turned into what the slot's keys are measured from: the playhead
     * goes to the key as it is pressed, and what the slot follows may stand elsewhere by then.
     */
    private final class KeyDrag {

        private final UUID slot;
        private final float time;
        private final Vector3f keyed;

        /** The plane: where the mark was, and the way the view looked. */
        private final Vec3 mark;

        private final Vec3 facing;

        /** Where the press met the plane: the mark is rarely pressed dead centre. */
        private final Vec3 pressed;

        private final double u;
        private final double v;
        private final double width;
        private final double height;
        private final CompoundTag before;
        private final int versionBefore;

        /** Null until the pointer has gone far enough to be a drag. */
        @Nullable
        private Vector3f now;

        KeyDrag(PickedKey key, Vector3f keyed, Vec3 mark, Vec3 facing, Vec3 pressed, double[] at, double[] size) {
            this.slot = key.slot().id;
            this.time = key.time();
            this.keyed = keyed;
            this.mark = mark;
            this.facing = facing;
            this.pressed = pressed;
            this.u = at[0];
            this.v = at[1];
            this.width = size[0];
            this.height = size[1];
            this.before = preview.state().document.snapshot();
            this.versionBefore = preview.state().document.version();
        }

        void to(double toU, double toV) {
            if (now == null && Math.hypot((toU - u) * width, (toV - v) * height) < DRAG_PIXELS) {
                return;
            }
            SequenceDocument document = preview.state().document;
            Slot held = document.slot(slot);
            SequenceOrigin origin = held == null ? null : frame(held);
            Vec3[] ray = GameSelection.ray(toU, toV);
            Vec3 at = ray == null ? null : onPlane(ray, mark, facing);
            if (origin == null || at == null) {
                return;
            }
            Vec3 offset = at.subtract(pressed);
            if (offset.lengthSqr() > REACH * REACH) {
                offset = offset.normalize().scale(REACH);
            }
            // a direction, not a place: what the keys are measured from turns it and does not shift it
            Vector3f to = origin.fromLevel(origin.position().add(offset)).add(keyed);
            if (now != null && to.distanceSquared(now) < 1e-10f) {
                return;
            }
            now = to;
            document.keyPosition(held, time, to.x, to.y, to.z);
        }

        void end(boolean undone) {
            SequenceDocument document = preview.state().document;
            if (document.version() == versionBefore) {
                return;
            }
            SequenceTimelineView rows = timeline.get();
            if (undone) {
                SequenceSettingsRowEditor.restore(rows, document, before);
                return;
            }
            CompoundTag after = document.snapshot();
            rows.pushApplied(
                    "es.sequence.edit.value",
                    () -> SequenceSettingsRowEditor.restore(rows, document, after),
                    () -> SequenceSettingsRowEditor.restore(rows, document, before));
            rows.requestRebuild();
        }
    }

    /** Where {@code ray} meets the plane through {@code point} facing {@code normal}; null running along it. */
    @Nullable
    private static Vec3 onPlane(Vec3[] ray, Vec3 point, Vec3 normal) {
        Vec3 along = ray[1].subtract(ray[0]);
        double towards = along.dot(normal);
        if (Math.abs(towards) < 1e-9) {
            return null;
        }
        return ray[0].add(along.scale(point.subtract(ray[0]).dot(normal) / towards));
    }

    /**
     * A key's mark pressed: the playhead goes to the key, as a click has it, and on a sequence that can be written the
     * key is held, to be dragged ({@link #frame}) till {@link #release} or {@link #cancel}.
     *
     * @param width  of the picture, in pixels
     * @param height of the picture, in pixels
     * @return whether the key is held
     */
    boolean pressKey(PickedKey key, double u, double v, double width, double height) {
        SequenceOrigin origin = frame(key.slot());
        SequencePoses.Track track = poses.of(key.slot());
        Vec3[] ray = GameSelection.ray(u, v);
        // where its mark is drawn now: from the playhead it is about to leave
        Vector3f keyed = track == null ? null : track.position(key.time());
        Vec3 mark = origin == null || keyed == null ? null : origin.toLevel(keyed.x, keyed.y, keyed.z);
        Vector3f look = GameSelection.look();
        Vec3 facing = new Vec3(look.x, look.y, look.z);
        Vec3 pressed = ray == null || mark == null ? null : onPlane(ray, mark, facing);
        // Not the camera the view is flown as: pressed, the playhead goes to the key and the view with it, so the
        // pointer's ray would start from the key it is dragging. A click still goes to the key
        boolean held = preview.state().writable && pressed != null && !isFlown(key.slot());
        if (held) {
            // a playback running on would take the playhead off the key again
            preview.pause();
        }
        preview.state().setPlayhead(key.time());
        if (held) {
            keyDrag = new KeyDrag(key, keyed, mark, facing, pressed, new double[] {u, v}, new double[] {width, height});
        }
        return held;
    }

    /** Picture {@code u, v}; null off screen. */
    @Nullable
    double[] markForTests(Slot slot, float time) {
        SequenceOrigin origin = frame(slot);
        SequencePoses.Track track = poses.of(slot);
        if (origin == null || track == null) {
            return null;
        }
        Vector3f local = track.position(time);
        return GameSelection.toPicture(origin.toLevel(local.x, local.y, local.z));
    }

    /**
     * What was drawn in the level: the slot's name (empty for none), key marks along its path, whether a line was
     * drawn to what a picked look-at / focus track aims at, and a light's reach as type and range (empty for none).
     */
    record Drawn(String slot, int keys, boolean aimed, String reach) {}

    private static final Drawn NOTHING = new Drawn("", 0, false, "");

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
     * Draws how far the light in {@code slot} reaches from {@code at}: a point light's sphere, a spot's cone with its
     * inner angle fainter inside. The light as it plays just now, tracks and all, when the preview has one; else as the
     * slot sets it up, with what is keyed of its range and angles at the playhead.
     *
     * @return what was drawn, for a test: the light's type and its range
     */
    private String reach(PoseStack pose, VertexConsumer lines, Vec3 cameraAt, Vec3 at, Slot slot, int colour) {
        SequenceTarget target = playing(slot);
        PrefabInstance tree = target == null ? null : target.local();
        LightComponent live =
                tree == null || tree.isDestroyed() ? null : tree.root().getComponentInChildren(LightComponent.class);
        float playhead = preview.state().playhead();
        LightComponent light = live;
        Quaternionf turn = new Quaternionf();
        if (live != null) {
            turn.set(tree.root().levelRotation(FrameTime.partialTicks()));
        } else {
            light = SequenceCamera.lightOf(slot.settings);
            light.range = poses.lens(slot, "range", playhead, light.range);
            light.outerAngle = poses.lens(slot, "outerAngle", playhead, light.outerAngle);
            light.innerAngle = poses.lens(slot, "innerAngle", playhead, light.innerAngle);
            // a light shines down its −Z, as a lens looks
            turn.set(keyedTurn(slot)).rotateY((float) Math.PI);
        }
        for (var edge : LightGizmo.reach(light.type, light.range, light.outerAngle)) {
            line(pose, lines, cameraAt, turned(at, turn, edge.getA()), turned(at, turn, edge.getB()), colour);
        }
        if (light.type == LightComponent.Type.SPOT && light.innerAngle < light.outerAngle) {
            int faint = colour & 0x00FFFFFF | 0x70000000;
            for (var edge : LightGizmo.rim(light.range, light.innerAngle)) {
                line(pose, lines, cameraAt, turned(at, turn, edge.getA()), turned(at, turn, edge.getB()), faint);
            }
        }
        return light.type + " " + light.range;
    }

    private static Vec3 turned(Vec3 at, Quaternionf turn, Vector3f own) {
        Vector3f there = turn.transform(new Vector3f(own));
        return at.add(there.x, there.y, there.z);
    }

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
            // a lens looks down its −Z; the camera's own lens roll property adds to the transform's roll, about the
            // way it looks
            lens.rotation
                    .set(keyedTurn(slot))
                    .rotateZ(poses.lens(slot, "roll", playhead, 0f) * Mth.DEG_TO_RAD)
                    .rotateY((float) Math.PI);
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
        if (view == null) {
            return;
        }
        // drawn into the level, which a shader pack may be drawing: lines through walls there have to write depth
        RenderType heavy = ESRenderTypes.levelThickXrayLines();
        // the origin, always: the sequence's keys are measured from it (doc 69 §32). Away from its scene the preview
        // is laid out in front of the player, and the scene's numbers are no place here
        boolean scene = view.preview.inScene() && view.preview.atScene();
        SequenceOrigin laidOut = !view.preview.inScene() || scene ? view.preview.layoutOrigin() : view.preview.origin();
        if (laidOut != null) {
            int colour = view.timeline.get().originPicked() ? ORIGIN_PICKED_COLOUR : ORIGIN_COLOUR;
            origin(pose, buffers.getBuffer(heavy), cameraAt, laidOut, colour);
            buffers.endBatch(heavy);
            // named, and said whether it is saved: a cross and an arrow alone say nothing of what they are (§33)
            originLabel(
                    pose,
                    buffers,
                    cameraAt,
                    laidOut,
                    colour,
                    scene ? "es.sequence.origin.label.scene" : "es.sequence.origin.label.tab");
        }
        Slot slot = view.picked();
        SequenceOrigin origin = slot == null ? null : view.frame(slot);
        if (origin == null || slot == null) {
            buffers.endBatch(heavy);
            return;
        }
        int marked = 0;
        boolean aimed = false;
        String reach = "";
        VertexConsumer lines = buffers.getBuffer(heavy);
        float playhead = view.preview.state().playhead();
        int colour = SequenceIcons.colourOf(slot.kind);
        SequencePoses.Track track = view.poses.of(slot);
        boolean flown = view.isFlown(slot);
        if (track != null && track.placed()) {
            path(pose, lines, cameraAt, origin, track, colour);
            for (float time : track.keys()) {
                Vector3f local = track.position(time);
                boolean here = Math.abs(time - playhead) < 1e-3f;
                if (here && flown) {
                    // flown, its mark would be a box round the eye
                    continue;
                }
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
            float yaw = Orientation.yawPitchRollOf(view.keyedTurn(slot), new Vector3f()).x;
            if (slot.kind == SequenceBinding.Kind.CAMERA) {
                frame(pose, lines, cameraAt, at, view.lens(slot), colour);
            } else if (slot.kind == SequenceBinding.Kind.LIGHT) {
                if (!flown) {
                    mark(pose, lines, cameraAt, at, KEY_AT_PLAYHEAD, colour);
                }
                reach = view.reach(pose, lines, cameraAt, at, slot, colour);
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
        view.drawControls(pose, lines, cameraAt, slot);
        buffers.endBatch(heavy);
        view.drawnLast = new Drawn(slot.name, marked, aimed, reach);
        view.drawnPass = passes;
    }

    /** Drawn after the level, over it, as the Game view's handles are. */
    public static void drawHandles(
            Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers, float partialTicks) {
        SequenceWorldView view = drawn();
        if (view != null && (view.pose != null || view.originPose != null || view.controlPose != null)) {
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

    /** The origin's mark: a cross on the ground and an arrow the way it faces. */
    private static void origin(PoseStack pose, VertexConsumer lines, Vec3 cameraAt, SequenceOrigin origin, int colour) {
        Vec3 at = origin.position().add(0, 0.05, 0);
        Vec3 ahead = Vec3.directionFromRotation(0f, origin.yaw());
        Vec3 left = new Vec3(ahead.z, 0, -ahead.x);
        line(pose, lines, cameraAt, at.subtract(left.scale(ORIGIN_CROSS)), at.add(left.scale(ORIGIN_CROSS)), colour);
        line(pose, lines, cameraAt, at.subtract(ahead.scale(ORIGIN_CROSS)), at, colour);
        Vec3 tip = at.add(ahead.scale(ORIGIN_ARROW));
        line(pose, lines, cameraAt, at, tip, colour);
        Vec3 back = tip.subtract(ahead.scale(ORIGIN_CROSS));
        line(pose, lines, cameraAt, tip, back.add(left.scale(ORIGIN_CROSS * 0.6)), colour);
        line(pose, lines, cameraAt, tip, back.subtract(left.scale(ORIGIN_CROSS * 0.6)), colour);
    }

    /**
     * The origin's name under its cross, facing the view, seen through the ground and walls as the lines are, and as
     * large in the picture however far it is. Under, not over: over it are the handles' up arrow and whoever stands
     * there.
     */
    private static void originLabel(
            PoseStack pose,
            MultiBufferSource.BufferSource buffers,
            Vec3 cameraAt,
            SequenceOrigin origin,
            int colour,
            String saysKey) {
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        Vec3 at = origin.position();
        float scale = (float) (ORIGIN_LABEL_SCALE * Math.max(1.0, at.distanceTo(cameraAt)));
        Component name = Component.translatable("es.sequence.origin");
        Component says = Component.translatable(saysKey);
        pose.pushPose();
        pose.translate(at.x - cameraAt.x, at.y - cameraAt.y, at.z - cameraAt.z);
        pose.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(scale, -scale, scale);
        Matrix4f matrix = pose.last().pose();
        int backdrop = (int) (minecraft.options.getBackgroundOpacity(0.25f) * 255f) << 24;
        font.drawInBatch(
                name,
                -font.width(name) / 2f,
                ORIGIN_LABEL_BELOW,
                colour,
                false,
                matrix,
                buffers,
                Font.DisplayMode.SEE_THROUGH,
                backdrop,
                LightTexture.FULL_BRIGHT);
        font.drawInBatch(
                says,
                -font.width(says) / 2f,
                ORIGIN_LABEL_BELOW + font.lineHeight,
                ORIGIN_COLOUR,
                false,
                matrix,
                buffers,
                Font.DisplayMode.SEE_THROUGH,
                backdrop,
                LightTexture.FULL_BRIGHT);
        pose.popPose();
        buffers.endBatch();
    }

    /** Text pixels under the origin its name begins, and a text pixel's size in blocks per block away. */
    private static final float ORIGIN_LABEL_BELOW = 8f;

    private static final double ORIGIN_LABEL_SCALE = 0.006;

    /** Half the origin's cross, and its arrow's length, in blocks. */
    private static final double ORIGIN_CROSS = 0.4;

    private static final double ORIGIN_ARROW = 1.5;

    private static final int ORIGIN_COLOUR = 0xFFB0B0B0;

    /** With the sequence's own row picked, when its handles are on it. */
    private static final int ORIGIN_PICKED_COLOUR = 0xFFFFC33A;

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
