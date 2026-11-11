package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Unreal's transform widget in the Game view (doc 63 §11.12): arrows along each axis to move the body selected in the
 * Runtime pane, and a ring to turn it about up — a body faces one way and no other. W, E and Q switch, X between the
 * world's axes and the body's own, as in the Scene. Drawn over the picture, where it stays on top, and grabbed where
 * it is drawn: {@code picture} is where the picture is on screen, {@code x, y, width, height}.
 */
public final class GameGizmo {

    public enum Mode { NONE, MOVE, TURN }

    /** Where a drag has put a body, to be told to the server. */
    public record Change(Entity entity, Vec3 position, float yaw) {
    }

    /** How long an arrow, and how wide the ring, look on screen. */
    private static final float HANDLE_PIXELS = 60;
    /** How near a press must be to grab a handle, and to light it. */
    private static final float GRAB_PIXELS = 5;
    private static final float WIDTH = 2;
    private static final int RING_SEGMENTS = 48;
    private static final Vec3[] WORLD_AXES = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
    private static final int[] COLOURS = {0xFFE04040, 0xFF40D040, 0xFF4070FF};
    /** Unreal's, for the handle under the pointer and the one held. */
    private static final int LIT = 0xFFFFE040;
    /** The ring's number, after the three arrows. */
    private static final int RING = 3;
    /** An arrow within about eight degrees of the view, seen almost end on. */
    private static final double ALONG_VIEW = 0.02;
    private static final float MIN_ARROW_PIXELS = 8;
    /** The furthest one drag takes a body from where it was grabbed, well inside what the server lets the view reach. */
    private static final double MAX_DRAG = 64;

    private Mode mode = Mode.MOVE;
    private boolean local;

    @Nullable
    private Entity dragging;
    private int held = -1;
    private Vec3 startPos = Vec3.ZERO;
    private Vec3 nowPos = Vec3.ZERO;
    private float startYaw;
    private float nowYaw;
    /** Where along the arrow the press was; or, on the ring, the angle last seen and how far it has turned. */
    private double grabbed;
    private double lastAngle;
    private double turned;
    /** The body a drag moved, until where it was left has been sent — after the release, too. */
    @Nullable
    private Entity moved;
    private boolean unsent;

    public Mode mode() {
        return mode;
    }

    public void setMode(Mode mode) {
        this.mode = mode;
    }

    public boolean isLocal() {
        return local;
    }

    public void toggleSpace() {
        local = !local;
    }

    public boolean isDragging() {
        return dragging != null;
    }

    /** The axes the arrows point along: the world's, or the body's, turned with it. */
    private Vec3[] axes(float yaw) {
        if (!local) {
            return WORLD_AXES;
        }
        float radians = yaw * Mth.DEG_TO_RAD;
        return new Vec3[]{new Vec3(Mth.cos(radians), 0, Mth.sin(radians)), WORLD_AXES[1],
                Vec3.directionFromRotation(0f, yaw)};
    }

    /** Where it stands: the body's feet, where it would be put down — or where a drag has it. */
    private Vec3 origin(Entity entity) {
        return dragging == entity ? nowPos : entity.position();
    }

    private float yaw(Entity entity) {
        return dragging == entity ? nowYaw : entity.getYRot();
    }

    @Nullable
    private static float[] screen(Vec3 point, float[] picture) {
        double[] uv = GameSelection.toPicture(point);
        return uv == null ? null
                : new float[]{(float) (picture[0] + uv[0] * picture[2]), (float) (picture[1] + uv[1] * picture[3])};
    }

    /** How long, in blocks, a handle is at {@code origin} to look {@link #HANDLE_PIXELS} long, however far it is. */
    private static double length(Vec3 origin, float[] picture) {
        Vec3[] ray = GameSelection.ray(0.5, 0.5);
        if (ray == null) {
            return 1;
        }
        Vec3 view = ray[1].subtract(ray[0]).normalize();
        Vec3 across = Math.abs(view.y) > 0.99 ? WORLD_AXES[0] : view.cross(WORLD_AXES[1]).normalize();
        double probe = Math.max(0.1, GameSelection.distance(origin) * 0.05);
        float[] at = screen(origin, picture);
        float[] beside = screen(origin.add(across.scale(probe)), picture);
        if (at == null || beside == null) {
            return 1;
        }
        double pixelsPerBlock = Math.hypot(beside[0] - at[0], beside[1] - at[1]) / probe;
        return pixelsPerBlock < 1e-3 ? 1 : HANDLE_PIXELS / pixelsPerBlock;
    }

    /** The handle {@code (x, y)} on screen is on, nearest first; -1 for none. */
    public int handleAt(Entity entity, float[] picture, float x, float y) {
        if (mode == Mode.NONE) {
            return -1;
        }
        Vec3 origin = origin(entity);
        double length = length(origin, picture);
        float[] at = screen(origin, picture);
        if (at == null) {
            return -1;
        }
        int best = -1;
        double nearest = GRAB_PIXELS;
        if (mode == Mode.MOVE) {
            Vec3[] axes = axes(yaw(entity));
            for (int axis = 0; axis < 3; axis++) {
                float[] end = screen(origin.add(axes[axis].scale(length)), picture);
                // an arrow seen end on is not grabbed: dragging it says nothing of where along it
                double distance = end == null || Math.hypot(end[0] - at[0], end[1] - at[1]) < MIN_ARROW_PIXELS
                        ? Double.MAX_VALUE : toSegment(x, y, at, end);
                if (distance < nearest) {
                    nearest = distance;
                    best = axis;
                }
            }
        } else {
            float[] previous = null;
            for (int i = 0; i <= RING_SEGMENTS; i++) {
                float[] point = screen(ringPoint(origin, length, i), picture);
                if (previous != null && point != null && toSegment(x, y, previous, point) < nearest) {
                    nearest = toSegment(x, y, previous, point);
                    best = RING;
                }
                previous = point;
            }
        }
        return best;
    }

    /**
     * For tests: an arrow's middle on screen, which way along it is out, and how long it looks — {@code x, y, dx, dy,
     * length}; null off screen.
     */
    @Nullable
    public float[] arrowForTests(Entity entity, float[] picture, int axis) {
        Vec3 origin = origin(entity);
        float[] at = screen(origin, picture);
        float[] end = screen(origin.add(axes(yaw(entity))[axis].scale(length(origin, picture))), picture);
        if (at == null || end == null) {
            return null;
        }
        float dx = end[0] - at[0];
        float dy = end[1] - at[1];
        float length = (float) Math.hypot(dx, dy);
        return new float[]{(at[0] + end[0]) / 2, (at[1] + end[1]) / 2, dx / length, dy / length, length};
    }

    /** For tests: where on screen the ring is at {@code degrees} round from the world's east; null off screen. */
    @Nullable
    public float[] ringForTests(Entity entity, float[] picture, double degrees) {
        Vec3 origin = origin(entity);
        double radius = length(origin, picture);
        double radians = Math.toRadians(degrees);
        return screen(origin.add(Math.cos(radians) * radius, 0, Math.sin(radians) * radius), picture);
    }

    private static Vec3 ringPoint(Vec3 origin, double radius, int segment) {
        double angle = segment * Math.PI * 2 / RING_SEGMENTS;
        return origin.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    private static double toSegment(float x, float y, float[] a, float[] b) {
        double dx = b[0] - a[0];
        double dy = b[1] - a[1];
        double lengthSquared = dx * dx + dy * dy;
        double t = lengthSquared < 1e-6 ? 0 : Mth.clamp(((x - a[0]) * dx + (y - a[1]) * dy) / lengthSquared, 0, 1);
        return Math.hypot(x - (a[0] + t * dx), y - (a[1] + t * dy));
    }

    /** A press at {@code (x, y)}: a drag of the handle it is on begun. @return whether it was on one */
    public boolean grab(Entity entity, float[] picture, float x, float y) {
        int handle = handleAt(entity, picture, x, y);
        if (handle < 0) {
            return false;
        }
        startPos = nowPos = entity.position();
        startYaw = nowYaw = entity.getYRot();
        dragging = entity;
        held = handle;
        Double along = along(picture, x, y);
        if (along == null) {
            release();
            return false;
        }
        grabbed = along;
        lastAngle = along;
        turned = 0;
        return true;
    }

    /** The pointer at {@code (x, y)} with a handle held: the body where the handle would have it, here too. */
    public void drag(float[] picture, float x, float y) {
        if (dragging == null) {
            return;
        }
        Double along = along(picture, x, y);
        if (along == null) {
            return;
        }
        if (held == RING) {
            turned += Mth.wrapDegrees(along - lastAngle);
            lastAngle = along;
            nowYaw = Mth.wrapDegrees((float) (startYaw + turned));
        } else {
            nowPos = startPos.add(axes(startYaw)[held].scale(Mth.clamp(along - grabbed, -MAX_DRAG, MAX_DRAG)));
        }
        moved = dragging;
        unsent = true;
        // ⚠️ on this client at once only while it is frozen, when it takes nothing from the server until it ticks again.
        // Running, it shows what the server says, a beat behind the handle: put here too, the server's every tick
        // pulled it back to where it had been and the drag put it forward again, a flicker for as long as it lasted
        if (dragging.level().tickRateManager().isEntityFrozen(dragging)) {
            place(dragging, nowPos, nowYaw);
        }
    }

    public void release() {
        dragging = null;
        held = -1;
    }

    /** What a drag has done since last asked, to be sent; null with nothing new. */
    @Nullable
    public Change takeChange() {
        if (!unsent || moved == null) {
            return null;
        }
        unsent = false;
        return new Change(moved, nowPos, nowYaw);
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

    /**
     * Where the pointer is along the held handle: how far along the arrow's line from where the drag began, or the
     * angle about up on the ring's plane. Null where the pointer's ray says nothing of it — along the arrow itself, or
     * level with the ring.
     */
    @Nullable
    private Double along(float[] picture, float x, float y) {
        Vec3[] ray = GameSelection.ray((x - picture[0]) / picture[2], (y - picture[1]) / picture[3]);
        if (ray == null) {
            return null;
        }
        Vec3 from = ray[0];
        Vec3 direction = ray[1].subtract(ray[0]).normalize();
        if (held == RING) {
            if (Math.abs(direction.y) < 1e-6) {
                return null;
            }
            double s = (startPos.y - from.y) / direction.y;
            if (s < 0) {
                return null;
            }
            Vec3 on = from.add(direction.scale(s));
            return Math.toDegrees(Math.atan2(-(on.x - startPos.x), on.z - startPos.z));
        }
        // the point of the arrow's line nearest the pointer's ray — ⚠️ none for an arrow nearly along the view, where a
        // pixel is a hundred blocks, nor behind the camera
        Vec3 axis = axes(startYaw)[held];
        Vec3 between = startPos.subtract(from);
        double b = axis.dot(direction);
        double denominator = 1 - b * b;
        if (denominator < ALONG_VIEW) {
            return null;
        }
        double t = (b * direction.dot(between) - axis.dot(between)) / denominator;
        return direction.dot(between) + b * t > 0 ? t : null;
    }

    /** Over the picture, {@code mouseX, mouseY} lighting the handle under it. */
    public void draw(GuiGraphics graphics, float[] picture, Entity entity, float mouseX, float mouseY) {
        if (mode == Mode.NONE) {
            return;
        }
        Vec3 origin = origin(entity);
        float[] at = screen(origin, picture);
        if (at == null) {
            return;
        }
        double length = length(origin, picture);
        int lit = dragging == entity ? held : handleAt(entity, picture, mouseX, mouseY);
        graphics.flush();
        Matrix4f pose = graphics.pose().last().pose();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (mode == Mode.MOVE) {
            Vec3[] axes = axes(yaw(entity));
            for (int axis = 0; axis < 3; axis++) {
                float[] end = screen(origin.add(axes[axis].scale(length)), picture);
                if (end != null) {
                    arrow(buffer, pose, at, end, lit == axis ? LIT : COLOURS[axis]);
                }
            }
        } else {
            int colour = lit == RING ? LIT : COLOURS[1];
            float[] previous = null;
            for (int i = 0; i <= RING_SEGMENTS; i++) {
                float[] point = screen(ringPoint(origin, length, i), picture);
                if (previous != null && point != null) {
                    line(buffer, pose, previous, point, WIDTH, colour);
                }
                previous = point;
            }
            // which way it faces, for the turn to be read
            float[] facing = screen(origin.add(Vec3.directionFromRotation(0f, yaw(entity)).scale(length)), picture);
            if (facing != null) {
                line(buffer, pose, at, facing, WIDTH / 2, colour);
            }
        }
        // ⚠️ nothing to draw when every handle falls on one point (a picture squeezed to nothing, the camera at the body)
        MeshData mesh = buffer.build();
        if (mesh != null) {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static void arrow(BufferBuilder buffer, Matrix4f pose, float[] from, float[] to, int colour) {
        line(buffer, pose, from, to, WIDTH, colour);
        float dx = to[0] - from[0];
        float dy = to[1] - from[1];
        float length = (float) Math.hypot(dx, dy);
        if (length < 1e-3f) {
            return;
        }
        float ux = dx / length;
        float uy = dy / length;
        float tipX = to[0] + ux * 6;
        float tipY = to[1] + uy * 6;
        vertex(buffer, pose, to[0] - uy * 3, to[1] + ux * 3, colour);
        vertex(buffer, pose, tipX, tipY, colour);
        vertex(buffer, pose, tipX, tipY, colour);
        vertex(buffer, pose, to[0] + uy * 3, to[1] - ux * 3, colour);
    }

    private static void line(BufferBuilder buffer, Matrix4f pose, float[] from, float[] to, float width, int colour) {
        float dx = to[0] - from[0];
        float dy = to[1] - from[1];
        float length = (float) Math.hypot(dx, dy);
        if (length < 1e-3f) {
            return;
        }
        float nx = -dy / length * width / 2;
        float ny = dx / length * width / 2;
        vertex(buffer, pose, from[0] + nx, from[1] + ny, colour);
        vertex(buffer, pose, to[0] + nx, to[1] + ny, colour);
        vertex(buffer, pose, to[0] - nx, to[1] - ny, colour);
        vertex(buffer, pose, from[0] - nx, from[1] - ny, colour);
    }

    private static void vertex(BufferBuilder buffer, Matrix4f pose, float x, float y, int colour) {
        buffer.addVertex(pose, x, y, 0).setColor(colour);
    }
}
