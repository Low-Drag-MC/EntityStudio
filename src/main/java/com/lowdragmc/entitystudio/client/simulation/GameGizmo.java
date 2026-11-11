package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.GizmoView;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.math.ITransform;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The Game view's transform gizmo (doc 63 §11.16): the Scene's {@link TransformGizmo}, seen through the game's camera, on
 * the body selected in the Runtime pane — Unreal's widget in its ejected viewport. A body has only a position and a
 * facing: no scale, and a rotation only turns it about up.
 */
public final class GameGizmo {

    public record Change(int entityId, Vec3 position, float yaw) {
    }

    /**
     * Furthest a drag takes a body from where it was grabbed, in blocks: towards the horizon a handle meets its plane or
     * line ever further out, and the server would put the body where nothing is loaded.
     */
    private static final double REACH = 64;

    private final TransformGizmo gizmo = new TransformGizmo();
    private final Camera camera = new Camera();
    /** ⚠️ A new one for each body: the gizmo ends a drag only when handed a different transform. */
    @Nullable
    private Body body;
    /** Not yet sent to the server, by body: kept past the release. */
    private final Map<Integer, Change> unsent = new LinkedHashMap<>();

    public GameGizmo() {
        gizmo.setView(camera);
        gizmo.setMode(TransformGizmo.Mode.TRANSLATE);
        gizmo.setSpace(TransformGizmo.Space.GLOBAL);
    }

    public TransformGizmo.Mode mode() {
        return gizmo.getMode();
    }

    /** @return false for {@code SCALE}: bodies are not scaled */
    public boolean setMode(TransformGizmo.Mode mode) {
        if (mode == TransformGizmo.Mode.SCALE) {
            return false;
        }
        gizmo.setMode(mode);
        return true;
    }

    public TransformGizmo.Space space() {
        return gizmo.getSpace();
    }

    public void toggleSpace() {
        gizmo.setSpace(gizmo.getSpace() == TransformGizmo.Space.LOCAL ? TransformGizmo.Space.GLOBAL
                : TransformGizmo.Space.LOCAL);
    }

    public boolean isDragging() {
        return gizmo.getDragHandle() != null;
    }

    /** Once a frame, with the selected body and the pointer as {@code u, v} of the picture. */
    public void frame(@Nullable Entity on, double u, double v, float partialTicks) {
        if (on != (body == null ? null : body.entity)) {
            body = on == null ? null : new Body(on);
            gizmo.setTargetTransform(body);
        }
        camera.u = u;
        camera.v = v;
        gizmo.updateFrame(partialTicks);
        if (body != null && !isDragging()) {
            body.letGo();
        }
    }

    /** @return whether a handle was pressed, its drag begun */
    public boolean press(double u, double v) {
        if (body == null) {
            return false;
        }
        camera.u = u;
        camera.v = v;
        body.grab();
        if (camera.mouseRay().map(gizmo::onMouseClick).orElse(false)) {
            return true;
        }
        body.letGo();
        return false;
    }

    public void release() {
        gizmo.onMouseRelease(null);
        if (body != null) {
            body.letGo();
        }
    }

    public List<Change> takeChanges() {
        if (unsent.isEmpty()) {
            return List.of();
        }
        List<Change> changes = List.copyOf(unsent.values());
        unsent.clear();
        return changes;
    }

    /** Lets go of the body and whatever was not sent: the world it is in is going. */
    public void forget() {
        body = null;
        gizmo.setTargetTransform(null);
        unsent.clear();
    }

    /**
     * Into the game's picture after the world. ⚠️ By then the world's renderer has popped the camera's rotation off the
     * model-view, and may have left the depth test on (clouds off, rain, the world border), which the gizmo's no-depth
     * render types do not turn off.
     */
    public void draw(Matrix4f cameraTurn, Vec3 cameraAt, MultiBufferSource.BufferSource buffers, float partialTicks) {
        if (body == null || gizmo.getMode() == TransformGizmo.Mode.NONE) {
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

    /** Picture {@code u, v} of the point {@code along} the arrow on {@code axis}; null with no body or off screen. */
    @Nullable
    public double[] arrowForTests(int axis, double along) {
        float out = (float) (TransformGizmo.AXIS_LENGTH * along);
        return pointForTests(axis == 0 ? out : 0, axis == 1 ? out : 0, axis == 2 ? out : 0);
    }

    /** Picture {@code u, v} of a point in the gizmo's own units; null with no body or off screen. */
    @Nullable
    public double[] pointForTests(float x, float y, float z) {
        if (body == null) {
            return null;
        }
        Vector3f point = new Vector3f(x, y, z);
        if (gizmo.getSpace() == TransformGizmo.Space.LOCAL) {
            body.rotation().transform(point);
        }
        Vector3f at = body.position().add(point.mul(gizmo.getGizmoScale()));
        return GameSelection.toPicture(new Vec3(at.x, at.y, at.z));
    }

    /** Picture {@code u, v} of the ring about up at {@code degrees} from the world's east. */
    @Nullable
    public double[] ringForTests(double degrees) {
        if (body == null) {
            return null;
        }
        double radians = Math.toRadians(degrees);
        double radius = TransformGizmo.RING_RADIUS * gizmo.getGizmoScale();
        Vector3f at = body.position();
        return GameSelection.toPicture(new Vec3(at.x + Math.cos(radians) * radius, at.y,
                at.z + Math.sin(radians) * radius));
    }

    /** As {@code Simulations.moveTo} does on the server: by the body's mover when one drives it. */
    public static void place(Entity entity, Vec3 at, float yaw) {
        MovementComponent mover = ESEntityRuntime.drivingMover(entity);
        if (mover != null) {
            mover.placeNow(at.x, at.y, at.z, yaw);
            return;
        }
        entity.moveTo(at.x, at.y, at.z, yaw, entity.getXRot());
        entity.setDeltaMovement(Vec3.ZERO);
        if (entity instanceof LivingEntity living) {
            living.setYBodyRot(yaw);
            living.setYHeadRot(yaw);
            living.yBodyRotO = yaw;
            living.yHeadRotO = yaw;
        }
    }

    private static Vector3f floats(Vec3 at) {
        return new Vector3f((float) at.x, (float) at.y, (float) at.z);
    }

    /** The body as a transform: its position and its yaw as a turn about up — while grabbed, where the drag has it. */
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
        private Vec3 nowPos = Vec3.ZERO;
        private float nowYaw;

        Body(Entity entity) {
            this.entity = entity;
        }

        void grab() {
            grabbedAt = entity.position();
            grabbedAtAsGiven = floats(grabbedAt);
            nowPos = grabbedAt;
            nowYaw = entity.getYRot();
        }

        void letGo() {
            grabbedAt = null;
        }

        /**
         * ⚠️ Placed on this client only while frozen. Running, it shows what the server says: placed here too, every
         * server update pulled it back a tick and the drag pushed it on again — a flicker.
         */
        private void moved() {
            unsent.put(entity.getId(), new Change(entity.getId(), nowPos, nowYaw));
            if (entity.level().tickRateManager().isEntityFrozen(entity)) {
                place(entity, nowPos, nowYaw);
            }
        }

        @Override
        public Vector3f position() {
            return floats(grabbedAt != null ? nowPos : entity.position());
        }

        @Override
        public Quaternionf rotation() {
            return new Quaternionf().rotationY(-(grabbedAt != null ? nowYaw : entity.getYRot()) * Mth.DEG_TO_RAD);
        }

        /** Applied as an offset from the grab in doubles, so axes the drag did not move stay exact. */
        @Override
        public void position(Vector3f position) {
            if (grabbedAt == null || !position.isFinite()) {
                return;
            }
            Vec3 offset = new Vec3(position.x - grabbedAtAsGiven.x, position.y - grabbedAtAsGiven.y,
                    position.z - grabbedAtAsGiven.z);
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
         * Only the twist about up. ⚠️ Not read off where the front points: past a quarter turn about a level axis the
         * front swings over and that yaw jumps by half a turn.
         */
        @Override
        public void rotation(Quaternionf rotation) {
            if (grabbedAt == null || rotation.y * rotation.y + rotation.w * rotation.w < 1e-8f) {
                return;
            }
            float yaw = Mth.wrapDegrees((float) Math.toDegrees(-2 * Math.atan2(rotation.y, rotation.w)));
            if (Mth.degreesDifferenceAbs(yaw, nowYaw) < 1e-3f) {
                return;
            }
            nowYaw = yaw;
            moved();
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
        public void localScale(Vector3f localScale) {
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
