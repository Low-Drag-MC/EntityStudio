package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.GizmoView;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The Game view's transform gizmo (doc 63 §11.16, §11.19): the Scene's {@link TransformGizmo} seen through the game's
 * camera, its tool and its space the Scene's own, on what the Inspector shows — Unreal's widget in its ejected viewport.
 * A body only moves, turns about up and tips about its own right: it has a position, a yaw and a pitch, and the server
 * places it. An object is moved, turned and scaled as the Scene does its own, on the side the Inspector shows.
 */
public final class GameGizmo {

    public record Move(int entityId, Vec3 position, float yaw, float pitch) {}

    /** Everything the gizmo reads of an object, read together where the object lives. */
    public record Placement(
            Matrix4f treeToLevel,
            Vector3f position,
            Quaternionf rotation,
            Vector3f localPosition,
            Quaternionf localRotation,
            Vector3f localScale) {}

    /** Where an object is read and written: this client's here and now, the server's on its thread. */
    public interface Side {

        Side HERE = new Side() {
            @Override
            public Placement read(Supplier<Placement> measure) {
                return measure.get();
            }

            @Override
            public void write(Runnable write) {
                write.run();
            }
        };

        /** @return null when it could not be read */
        @Nullable
        Placement read(Supplier<Placement> measure);

        void write(Runnable write);
    }

    /**
     * Furthest a drag takes a body from where it was grabbed, in blocks: towards the horizon a handle meets its plane or
     * line ever further out, and the server would put the body where nothing is loaded.
     */
    private static final double REACH = 64;

    private final TransformGizmo gizmo = new TransformGizmo();
    private final Camera camera = new Camera();
    /** A new one for each thing: the gizmo ends a drag only when handed a different transform. */
    @Nullable
    private ITransform target;
    /** Not yet sent to the server, by body: kept past the release. */
    private final Map<Integer, Move> unsent = new LinkedHashMap<>();

    public GameGizmo() {
        gizmo.setView(camera);
    }

    public void aim(@Nullable Entity body) {
        if (body == null ? target != null : !(target instanceof Body on && on.entity == body)) {
            retarget(body == null ? null : new Body(body));
        }
    }

    public void aim(ESObject object, Side side) {
        if (!(target instanceof Piece on && on.object == object && on.side == side)) {
            Piece piece = new Piece(object, side);
            retarget(piece.refresh() ? piece : null);
        }
    }

    /** A point the gizmo only moves: a paste's box by its middle, say. */
    public interface Anchor {

        Vec3 at();

        void moveTo(Vec3 at);
    }

    public void aimAt(Anchor anchor) {
        if (!(target instanceof Point on && on.anchor == anchor)) {
            retarget(new Point(anchor));
        }
    }

    private void retarget(@Nullable ITransform next) {
        target = next;
        gizmo.setTargetTransform(next);
        gizmo.setHandleFilter(
                next instanceof Body
                        ? this::bodyOffers
                        : next instanceof Point
                                ? handle -> gizmo.getMode() == TransformGizmo.Mode.TRANSLATE
                                : handle -> true);
    }

    /** No scale and no roll: about up, and about its own right, alone. */
    private boolean bodyOffers(TransformGizmo.Handle handle) {
        return switch (gizmo.getMode()) {
            case TRANSLATE -> true;
            case ROTATE -> handle == TransformGizmo.Handle.AXIS_X || handle == TransformGizmo.Handle.AXIS_Y;
            default -> false;
        };
    }

    public boolean hasTarget() {
        return target != null;
    }

    public boolean onBody() {
        return target instanceof Body;
    }

    public boolean isDragging() {
        return gizmo.getDragHandle() != null;
    }

    /** Where the drag has got to, for beside the pointer; null between drags. */
    @Nullable
    public String readout() {
        return gizmo.getReadoutText();
    }

    /** What an object's handles are drawn from, read again: once a frame, before {@link #frame}. */
    public void refresh() {
        if (target instanceof Piece piece && !piece.refresh()) {
            retarget(null);
        }
    }

    /**
     * With {@code tools} for the tool and the space — the Scene's gizmo — and the pointer as {@code u, v} of the picture.
     * A body's rings in its own space whatever {@code tools} say: about the world's east, its right ring is no pitch.
     */
    public void frame(TransformGizmo tools, double u, double v, float partialTicks) {
        gizmo.setMode(tools.getMode());
        gizmo.setSpace(
                target instanceof Body && tools.getMode() == TransformGizmo.Mode.ROTATE
                        ? TransformGizmo.Space.LOCAL
                        : tools.getSpace());
        camera.u = u;
        camera.v = v;
        gizmo.updateFrame(partialTicks);
        if (target instanceof Body body && !isDragging()) {
            body.letGo();
        }
    }

    /** @return whether a handle was pressed, its drag begun */
    public boolean press(double u, double v) {
        if (target == null) {
            return false;
        }
        camera.u = u;
        camera.v = v;
        if (target instanceof Body body) {
            body.grab();
        } else if (target instanceof Piece piece) {
            piece.grab();
        }
        if (camera.mouseRay().map(gizmo::onMouseClick).orElse(false)) {
            return true;
        }
        if (target instanceof Body body) {
            body.letGo();
        }
        return false;
    }

    public void release() {
        gizmo.onMouseRelease(null);
        if (target instanceof Body body) {
            body.letGo();
        }
    }

    /** The drag undone, as the Scene's right button does: what it moved put back where it was grabbed. */
    public void cancel() {
        gizmo.cancelDrag();
        release();
    }

    public List<Move> takeMoves() {
        if (unsent.isEmpty()) {
            return List.of();
        }
        List<Move> moves = List.copyOf(unsent.values());
        unsent.clear();
        return moves;
    }

    /** Lets go of what it is on and whatever was not sent: the world it is in is going. */
    public void forget() {
        retarget(null);
        unsent.clear();
    }

    /**
     * Into the game's picture after the world. By then the world's renderer has popped the camera's rotation off the
     * model-view, and may have left the depth test on (clouds off, rain, the world border), which the gizmo's no-depth
     * render types do not turn off.
     */
    public void draw(Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers, float partialTicks) {
        if (!gizmo.isActive()) {
            return;
        }
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            gizmo.preDraw(partialTicks);
            modelView.mul(cameraTurn);
            RenderSystem.applyModelViewMatrix();
            PoseStack pose = new PoseStack();
            pose.translate(-cameraAt.x, -cameraAt.y, -cameraAt.z);
            gizmo.draw(pose, buffers, partialTicks);
            buffers.endBatch();
        } finally {
            gizmo.postDraw(partialTicks);
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** Picture {@code u, v} of the point {@code along} the arrow on {@code axis}; null with nothing or off screen. */
    @Nullable
    public double[] arrowForTests(int axis, double along) {
        float out = (float) (TransformGizmo.AXIS_LENGTH * along);
        return pointForTests(axis == 0 ? out : 0, axis == 1 ? out : 0, axis == 2 ? out : 0);
    }

    /** Picture {@code u, v} of a point in the gizmo's own units, along its axes; null with nothing or off screen. */
    @Nullable
    public double[] pointForTests(float x, float y, float z) {
        if (target == null) {
            return null;
        }
        Vector3f point = new Vector3f(x, y, z);
        if (gizmo.getMode() == TransformGizmo.Mode.SCALE || gizmo.getSpace() == TransformGizmo.Space.LOCAL) {
            target.rotation().transform(point);
        }
        Vector3f at = target.position().add(point.mul(gizmo.getGizmoScale()));
        return GameSelection.toPicture(new Vec3(at.x, at.y, at.z));
    }

    /**
     * Picture {@code u, v} of the ring about {@code axis} at {@code degrees} round it — from the next axis along, towards
     * the one after (Y to Z about X, Z to X about Y); null with nothing or off screen.
     */
    @Nullable
    public double[] ringForTests(int axis, double degrees) {
        double radians = Math.toRadians(degrees);
        float cos = (float) Math.cos(radians) * TransformGizmo.RING_RADIUS;
        float sin = (float) Math.sin(radians) * TransformGizmo.RING_RADIUS;
        return switch (axis) {
            case 0 -> pointForTests(0, cos, sin);
            case 1 -> pointForTests(sin, 0, cos);
            default -> pointForTests(cos, sin, 0);
        };
    }

    private static Vector3f floats(Vec3 at) {
        return new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }

    private static Quaternionf turnOf(Matrix4f matrix) {
        return Rotations.of(matrix, new Quaternionf()).normalize();
    }

    /**
     * A body as a transform: its position, and its yaw as a turn about up — while grabbed, where the drag has it. Its
     * pitch is not in the turn: the rings are drawn in it, and the one about up has to stay level.
     */
    private final class Body implements ITransform {

        /**
         * Closer than this to the last position, in blocks, is no move: a press without a move, and every frame of a held
         * drag, come back as the same position a float's last bit off.
         */
        private static final double STILL = 1e-3;

        private final Entity entity;
        /** Null between drags. */
        @Nullable
        private Vec3 grabbedAt;
        /** As the gizmo has it, in floats: what it measures the drag from. */
        private Vector3f grabbedAtAsGiven = new Vector3f();

        private float grabbedYaw;
        private float grabbedPitch;
        private Vec3 nowPos = Vec3.ZERO;
        private float nowYaw;
        private float nowPitch;

        Body(Entity entity) {
            this.entity = entity;
        }

        void grab() {
            grabbedAt = entity.position();
            grabbedAtAsGiven = floats(grabbedAt);
            grabbedYaw = Simulations.yawOf(entity);
            grabbedPitch = Simulations.pitchOf(entity);
            nowPos = grabbedAt;
            nowYaw = grabbedYaw;
            nowPitch = grabbedPitch;
        }

        void letGo() {
            grabbedAt = null;
        }

        /**
         * Placed on this client only while frozen. Running, it shows what the server says: placed here too, every
         * server update pulled it back a tick and the drag pushed it on again — a flicker. One this client drives itself
         * is placed as its move is sent ({@link ClientSimulation#requestMove}).
         */
        private void moved() {
            unsent.put(entity.getId(), new Move(entity.getId(), nowPos, nowYaw, nowPitch));
            if (entity.level().tickRateManager().isEntityFrozen(entity)) {
                Simulations.moveTo(entity, nowPos, nowYaw, nowPitch);
            }
        }

        @Override
        public Vector3f position() {
            return floats(grabbedAt != null ? nowPos : entity.position());
        }

        @Override
        public Quaternionf rotation() {
            return new Quaternionf()
                    .rotationY(-(grabbedAt != null ? nowYaw : Simulations.yawOf(entity)) * Mth.DEG_TO_RAD);
        }

        /** Applied as an offset from the grab in doubles, so axes the drag did not move stay exact. */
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
            Vec3 at = grabbedAt.add(offset);
            if (at.distanceToSqr(nowPos) < STILL * STILL) {
                return;
            }
            nowPos = at;
            moved();
        }

        /**
         * The drag's turn since the grab, read off the ring it is on: about up a yaw, about its right a pitch. Not off
         * where the front points: past a quarter turn about a level axis the front swings over and that yaw jumps by half
         * a turn.
         */
        @Override
        public void rotation(Quaternionf rotation) {
            TransformGizmo.Handle ring = gizmo.getDragHandle();
            if (grabbedAt == null || !rotation.isFinite()) {
                return;
            }
            Quaternionf turn =
                    new Quaternionf().rotationY(grabbedYaw * Mth.DEG_TO_RAD).mul(rotation);
            if (ring == TransformGizmo.Handle.AXIS_Y) {
                float yaw = Mth.wrapDegrees(grabbedYaw - (float) Math.toDegrees(2 * Math.atan2(turn.y, turn.w)));
                if (Mth.degreesDifferenceAbs(yaw, nowYaw) >= 1e-3f) {
                    nowYaw = yaw;
                    moved();
                }
            } else if (ring == TransformGizmo.Handle.AXIS_X) {
                float pitch =
                        Mth.clamp(grabbedPitch + (float) Math.toDegrees(2 * Math.atan2(turn.x, turn.w)), -90f, 90f);
                if (Math.abs(pitch - nowPitch) >= 1e-3f) {
                    nowPitch = pitch;
                    moved();
                }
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

    /** An {@link Anchor} as a transform: a position, no turn, no scale. */
    private record Point(Anchor anchor) implements ITransform {

        @Override
        public Vector3f position() {
            return floats(anchor.at());
        }

        @Override
        public Quaternionf rotation() {
            return new Quaternionf();
        }

        @Override
        public void position(Vector3f position) {
            if (position.isFinite()) {
                anchor.moveTo(new Vec3(position.x, position.y, position.z));
            }
        }

        @Override
        public void rotation(Quaternionf rotation) {}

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
        public void localRotation(Quaternionf localRotation) {}

        @Override
        public void localScale(Vector3f localScale) {}
    }

    /**
     * An object where the level has it: its place in its tree, carried by what the tree is on. Read once a frame where
     * the object lives, and written there.
     */
    private static final class Piece implements ITransform {

        private final ESObject object;
        private final Side side;

        @Nullable
        private Placement placement;
        /**
         * What was last written, to the bit: a held drag hands the same value back every frame, and the object read back
         * from it is a rounding off it — the server's would be gone to and waited on every frame for nothing.
         */
        @Nullable
        private Vector3f wrotePosition;

        @Nullable
        private Quaternionf wroteRotation;

        @Nullable
        private Vector3f wroteScale;

        Piece(ESObject object, Side side) {
            this.object = object;
            this.side = side;
        }

        /** @return whether it is known where it is: false before it was ever read */
        boolean refresh() {
            Placement read = side.read(this::measure);
            if (read != null) {
                placement = read;
            }
            return placement != null;
        }

        /** Null once it is out of its tree — a reload's old object, till the Inspector shows the new one. */
        @Nullable
        private Placement measure() {
            PrefabInstance tree = object.tree();
            if (tree == null) {
                return null;
            }
            Matrix4f treeToLevel = tree.hostToWorld(new Matrix4f(), 1f);
            ESTransform transform = object.transform();
            return new Placement(
                    treeToLevel,
                    treeToLevel.transformPosition(transform.position()),
                    turnOf(treeToLevel).mul(transform.rotation()),
                    new Vector3f(transform.localPosition()),
                    new Quaternionf(transform.localRotation()),
                    new Vector3f(transform.localScale()));
        }

        private Placement at() {
            assert placement != null;
            return placement;
        }

        @Override
        public Vector3f position() {
            return new Vector3f(at().position());
        }

        @Override
        public Quaternionf rotation() {
            return new Quaternionf(at().rotation());
        }

        @Override
        public Vector3f localPosition() {
            return new Vector3f(at().localPosition());
        }

        @Override
        public Quaternionf localRotation() {
            return new Quaternionf(at().localRotation());
        }

        @Override
        public Vector3f localScale() {
            return new Vector3f(at().localScale());
        }

        @Override
        public void position(Vector3f position) {
            if (!position.isFinite() || position.equals(wrotePosition)) {
                return;
            }
            wrotePosition = new Vector3f(position);
            Vector3f inTree =
                    AffineInverse.of(at().treeToLevel(), new Matrix4f()).transformPosition(new Vector3f(position));
            side.write(() -> object.transform().position(inTree));
        }

        @Override
        public void rotation(Quaternionf rotation) {
            if (!rotation.isFinite() || rotation.equals(wroteRotation)) {
                return;
            }
            wroteRotation = new Quaternionf(rotation);
            Quaternionf inTree = turnOf(at().treeToLevel()).conjugate().mul(rotation);
            side.write(() -> object.transform().rotation(inTree));
        }

        @Override
        public void localPosition(Vector3f position) {
            Vector3f copy = new Vector3f(position);
            side.write(() -> object.transform().localPosition(copy));
        }

        @Override
        public void localRotation(Quaternionf rotation) {
            Quaternionf copy = new Quaternionf(rotation);
            side.write(() -> object.transform().localRotation(copy));
        }

        @Override
        public void localScale(Vector3f scale) {
            if (!scale.isFinite() || scale.equals(wroteScale)) {
                return;
            }
            wroteScale = new Vector3f(scale);
            Vector3f copy = new Vector3f(scale);
            side.write(() -> object.transform().localScale(copy));
        }

        /** A new drag: what it writes is written, whatever the last one left. */
        void grab() {
            wrotePosition = null;
            wroteRotation = null;
            wroteScale = null;
        }
    }

    /** The game's camera as last drawn, and the pointer's ray through the picture. */
    private static final class Camera implements GizmoView {

        private double u = -1;
        private double v = -1;

        @Override
        public Vector3f eyePos() {
            return floats(GameSelection.cameraAt());
        }

        @Override
        public Vector3f lookAt() {
            return eyePos().add(GameSelection.look());
        }

        @Override
        public Vector3f worldUp() {
            return new Vector3f(0, 1, 0);
        }

        @Override
        public boolean isOrtho() {
            return false;
        }

        @Override
        public float viewHalfHeight(float distance) {
            return GameSelection.viewHalfHeight(distance);
        }

        @Override
        public Optional<Ray> mouseRay() {
            Vec3[] ray = GameSelection.ray(u, v);
            if (ray == null) {
                return Optional.empty();
            }
            Vec3 along = ray[1].subtract(ray[0]);
            return Optional.of(Ray.create(floats(ray[0]), floats(along).normalize(), (float) along.length()));
        }
    }
}
