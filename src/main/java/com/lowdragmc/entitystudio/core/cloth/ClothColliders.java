package com.lowdragmc.entitystudio.core.cloth;

import java.util.Arrays;

/**
 * The shapes a cloth collides with this frame, in simulation space — UE's cloth collision particles: each a rigid frame
 * and a shape centred on it, with last frame's frame kept to move it smoothly through the substeps and to give it the
 * velocity its friction needs.
 *
 * <p>Filled every frame in the same order ({@link #beginFrame}, then the {@code add} calls): a collider is known by its
 * place in that order, as UE's are by index, so a source fills the same places every frame — one of its shapes left out
 * this frame (scaled away) keeps its place, {@link #skip}ped, rather than handing it to the next (UE updates its
 * colliders in place, {@code ChaosClothingSimulationCollider.cpp:451-457}). One new this frame, or back after being
 * left out, has no past and starts at rest; {@link #reset} forgets every past, for another set of shapes.
 *
 * <p>Arrays only grow; nothing here allocates once they are big enough.
 */
public final class ClothColliders {

    public enum Kind {
        SPHERE,
        /** Along its local Y, {@code size[1]} half the straight part (our physics asset's convention) */
        CAPSULE,
        /** {@code size} half extents */
        BOX,
        /** {@code size[0]} the scale applied to the hull */
        CONVEX,
        /**
         * Chaos's {@code FTaperedCapsule} along local Y: {@code size[0]} the radius of its +Y end, {@code size[1]} of its
         * -Y end, {@code size[2]} half the distance between them, {@code size[3]} 1 when it pushes only towards +X
         */
        TAPERED_CAPSULE,
        /**
         * Chaos's {@code FExtrudedTaperedCapsule}: the same along local Y, stretched along local X by {@code size[3]}
         * either way
         */
        EXTRUDED_TAPERED_CAPSULE
    }

    /** UE's {@code UE_THRESH_POINT_ON_PLANE}, 0.1 cm: the extra push a continuous contact gets */
    static final float POINT_ON_PLANE = 0.001f;

    private int count;
    private int previousCount;
    /** Whether each place holds a collider this frame, and whether it did last frame */
    private boolean[] active = new boolean[0];

    private boolean[] wasActive = new boolean[0];
    /** Fixed in the level this frame: no past, no motion through the substeps (the blocks) */
    private boolean[] still = new boolean[0];

    private Kind[] kinds = new Kind[0];
    private float[] size = new float[0];
    private ClothConvex[] convex = new ClothConvex[0];
    /** This frame's frames: position xyz, rotation xyzw */
    float[] position = new float[0];

    float[] rotation = new float[0];
    /** Last frame's, carried into this frame's space by the solver */
    float[] oldPosition = new float[0];

    float[] oldRotation = new float[0];
    /** Where each is at the current substep, its velocity and spin, and where it was the substep before */
    float[] x = new float[0];

    float[] r = new float[0];
    float[] v = new float[0];
    float[] w = new float[0];
    float[] lastX = new float[0];
    float[] lastR = new float[0];

    private final float[] scratch = new float[3];
    private final float[] corner = new float[9];
    /** {@link #distance}'s own: it is asked between steps, never with the solver's scratch in use, but kept apart all the same */
    private final float[] distanceLocal = new float[3];

    private final float[] distanceNormal = new float[3];
    private final float[] reflectLocal = new float[3];
    private final float[] reflectNormal = new float[3];

    public int count() {
        return count;
    }

    public Kind kind(int collider) {
        return kinds[collider];
    }

    /** Whether the place holds a collider this frame: false for one {@link #skip}ped. */
    public boolean active(int collider) {
        return active[collider];
    }

    /** Radius / half height / half extents / scale, by kind. */
    public float size(int collider, int axis) {
        return size[4 * collider + axis];
    }

    /** The collider's frame this frame: position xyz then rotation xyzw. */
    public void frame(int collider, float[] out) {
        System.arraycopy(position, 3 * collider, out, 0, 3);
        System.arraycopy(rotation, 4 * collider, out, 3, 4);
    }

    /** Starts this frame's list; last frame's become the old frames. */
    public void beginFrame() {
        System.arraycopy(position, 0, oldPosition, 0, 3 * count);
        System.arraycopy(rotation, 0, oldRotation, 0, 4 * count);
        System.arraycopy(active, 0, wasActive, 0, count);
        previousCount = count;
        count = 0;
    }

    /** Forgets every collider's past: the next frame's all start at rest, as new ones do. */
    public void reset() {
        count = 0;
        previousCount = 0;
    }

    /** Keeps the next place for a collider that is not there this frame (its bone scaled away). */
    public void skip() {
        grow(count + 1);
        still[count] = false;
        active[count++] = false;
    }

    public void addSphere(float px, float py, float pz, float qx, float qy, float qz, float qw, float radius) {
        add(Kind.SPHERE, px, py, pz, qx, qy, qz, qw, radius, 0, 0, 0, null);
    }

    public void addCapsule(
            float px, float py, float pz, float qx, float qy, float qz, float qw, float radius, float halfHeight) {
        add(Kind.CAPSULE, px, py, pz, qx, qy, qz, qw, radius, span(halfHeight), 0, 0, null);
    }

    /**
     * A half height as the size it spans: UE builds a capsule's two ends at ±Length/2 ({@code
     * ChaosClothingSimulationCollider.cpp:590-596, 648-656}), so a negative one is the same span with its ends the other
     * way round — a tapered capsule's radii swapped — and -0 is 0. Whatever a Java caller or a hand-edited asset gives:
     * the distances clamp along it, and a clamp to a span below zero throws.
     */
    private static float span(float halfHeight) {
        float h = Math.abs(halfHeight);
        return h == h ? h : 0;
    }

    public void addBox(
            float px, float py, float pz, float qx, float qy, float qz, float qw, float hx, float hy, float hz) {
        add(Kind.BOX, px, py, pz, qx, qy, qz, qw, hx, hy, hz, 0, null);
    }

    public void addConvex(
            float px, float py, float pz, float qx, float qy, float qz, float qw, ClothConvex hull, float scale) {
        add(Kind.CONVEX, px, py, pz, qx, qy, qz, qw, scale, 0, 0, 0, hull);
    }

    /**
     * Chaos's {@code FTaperedCapsule}: {@code topRadius} at its +Y end, {@code bottomRadius} at its -Y end,
     * {@code halfHeight} either side of its frame; {@code oneSided} pushes everything out towards its +X.
     */
    public void addTaperedCapsule(
            float px,
            float py,
            float pz,
            float qx,
            float qy,
            float qz,
            float qw,
            float topRadius,
            float bottomRadius,
            float halfHeight,
            boolean oneSided) {
        boolean swapped = halfHeight < 0;
        add(
                Kind.TAPERED_CAPSULE,
                px,
                py,
                pz,
                qx,
                qy,
                qz,
                qw,
                swapped ? bottomRadius : topRadius,
                swapped ? topRadius : bottomRadius,
                span(halfHeight),
                oneSided ? 1 : 0,
                null);
    }

    /** Chaos's {@code FExtrudedTaperedCapsule}: a tapered capsule stretched {@code halfWidth} either way along its X. */
    public void addExtrudedTaperedCapsule(
            float px,
            float py,
            float pz,
            float qx,
            float qy,
            float qz,
            float qw,
            float topRadius,
            float bottomRadius,
            float halfHeight,
            float halfWidth) {
        boolean swapped = halfHeight < 0;
        add(
                Kind.EXTRUDED_TAPERED_CAPSULE,
                px,
                py,
                pz,
                qx,
                qy,
                qz,
                qw,
                swapped ? bottomRadius : topRadius,
                swapped ? topRadius : bottomRadius,
                span(halfHeight),
                span(halfWidth),
                null);
    }

    /**
     * A box along the simulation's axes that stays where it is in the level all frame — a block: no past is kept for it
     * and it does not move through the substeps, whatever the cloth's reference bone carried.
     */
    public void addStillBox(float cx, float cy, float cz, float hx, float hy, float hz) {
        add(Kind.BOX, cx, cy, cz, 0, 0, 0, 1, hx, hy, hz, 0, null);
        still[count - 1] = true;
    }

    /** Whether the collider was added as one fixed in the level ({@link #addStillBox}). */
    public boolean still(int collider) {
        return still[collider];
    }

    /**
     * Whether a point is further than {@code thickness} from block box {@code c} along some axis, so its distance is
     * more than that and nothing would be pushed: the same answer the distance gives, without working it out — the
     * blocks are many and most are far from most of the cloth.
     */
    boolean clearOfStill(int c, float px, float py, float pz, float thickness) {
        return Math.abs(px - x[3 * c]) - size[4 * c] > thickness
                || Math.abs(py - x[3 * c + 1]) - size[4 * c + 1] > thickness
                || Math.abs(pz - x[3 * c + 2]) - size[4 * c + 2] > thickness;
    }

    /**
     * {@link #clearOfStill} for a move, what the continuous collision asks: the move from {@code s} to {@code e} keeps more
     * than {@code thickness} (and the march's own slack past a surface) off block box {@code c} along some axis, so no
     * point of it meets the grown box and sweeping it would find nothing.
     */
    boolean sweepClearOfStill(int c, float sx, float sy, float sz, float ex, float ey, float ez, float thickness) {
        float reach = thickness + 4 * EPSILON;
        return gap(sx, ex, x[3 * c], size[4 * c]) > reach
                || gap(sy, ey, x[3 * c + 1], size[4 * c + 1]) > reach
                || gap(sz, ez, x[3 * c + 2], size[4 * c + 2]) > reach;
    }

    /** How far the span between {@code a} and {@code b} keeps off the span {@code centre ± half}; below 0 overlapping. */
    private static float gap(float a, float b, float centre, float half) {
        return Math.max(Math.min(a, b) - centre, centre - Math.max(a, b)) - half;
    }

    private void add(
            Kind kind,
            float px,
            float py,
            float pz,
            float qx,
            float qy,
            float qz,
            float qw,
            float s0,
            float s1,
            float s2,
            float s3,
            ClothConvex hull) {
        grow(count + 1);
        int i = count++;
        active[i] = true;
        still[i] = false;
        kinds[i] = kind;
        size[4 * i] = s0;
        size[4 * i + 1] = s1;
        size[4 * i + 2] = s2;
        size[4 * i + 3] = s3;
        convex[i] = hull;
        position[3 * i] = px;
        position[3 * i + 1] = py;
        position[3 * i + 2] = pz;
        float length = (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        if (!(length > 1.0e-6f)) {
            qx = qy = qz = 0;
            qw = length = 1;
        }
        rotation[4 * i] = qx / length;
        rotation[4 * i + 1] = qy / length;
        rotation[4 * i + 2] = qz / length;
        rotation[4 * i + 3] = qw / length;
        if (i >= previousCount || !wasActive[i]) {
            // new this frame, or back: no history, no velocity
            System.arraycopy(position, 3 * i, oldPosition, 3 * i, 3);
            System.arraycopy(rotation, 4 * i, oldRotation, 4 * i, 4);
        }
    }

    private void grow(int needed) {
        if (kinds.length >= needed) {
            return;
        }
        int capacity = Math.max(needed, Math.max(8, kinds.length * 2));
        active = Arrays.copyOf(active, capacity);
        wasActive = Arrays.copyOf(wasActive, capacity);
        still = Arrays.copyOf(still, capacity);
        kinds = Arrays.copyOf(kinds, capacity);
        size = Arrays.copyOf(size, 4 * capacity);
        convex = Arrays.copyOf(convex, capacity);
        position = Arrays.copyOf(position, 3 * capacity);
        rotation = Arrays.copyOf(rotation, 4 * capacity);
        oldPosition = Arrays.copyOf(oldPosition, 3 * capacity);
        oldRotation = Arrays.copyOf(oldRotation, 4 * capacity);
        x = Arrays.copyOf(x, 3 * capacity);
        r = Arrays.copyOf(r, 4 * capacity);
        v = Arrays.copyOf(v, 3 * capacity);
        w = Arrays.copyOf(w, 3 * capacity);
        lastX = Arrays.copyOf(lastX, 3 * capacity);
        lastR = Arrays.copyOf(lastR, 4 * capacity);
    }

    // ---- the solver's side ----

    /** UE's {@code ResetCollisionStartPose}: no history, so no velocity this frame. */
    void resetOld() {
        System.arraycopy(position, 0, oldPosition, 0, 3 * count);
        System.arraycopy(rotation, 0, oldRotation, 0, 4 * count);
    }

    /**
     * UE's collider half of {@code ApplyPreSimulationTransforms}: last frame's frames go through the same rigid carry as
     * the particles, then into this frame's space; the substep state starts there.
     *
     * @param q      the carry's rotation; {@code t} its translation, after which {@code delta} (the origin's move) comes off
     */
    void carryOld(float qx, float qy, float qz, float qw, float tx, float ty, float tz, float dx, float dy, float dz) {
        for (int i = 0; i < count; i++) {
            if (still[i]) {
                // where it is in the level, all frame: it was there before the carry and is there after it
                System.arraycopy(position, 3 * i, oldPosition, 3 * i, 3);
                System.arraycopy(rotation, 4 * i, oldRotation, 4 * i, 4);
                System.arraycopy(position, 3 * i, x, 3 * i, 3);
                System.arraycopy(rotation, 4 * i, r, 4 * i, 4);
                v[3 * i] = v[3 * i + 1] = v[3 * i + 2] = 0;
                w[3 * i] = w[3 * i + 1] = w[3 * i + 2] = 0;
                continue;
            }
            rotate(qx, qy, qz, qw, oldPosition[3 * i], oldPosition[3 * i + 1], oldPosition[3 * i + 2], scratch);
            oldPosition[3 * i] = scratch[0] + tx - dx;
            oldPosition[3 * i + 1] = scratch[1] + ty - dy;
            oldPosition[3 * i + 2] = scratch[2] + tz - dz;
            float ax = oldRotation[4 * i],
                    ay = oldRotation[4 * i + 1],
                    az = oldRotation[4 * i + 2],
                    aw = oldRotation[4 * i + 3];
            // q * old: the old frame, then the carry
            oldRotation[4 * i] = qw * ax + qx * aw + qy * az - qz * ay;
            oldRotation[4 * i + 1] = qw * ay - qx * az + qy * aw + qz * ax;
            oldRotation[4 * i + 2] = qw * az + qx * ay - qy * ax + qz * aw;
            oldRotation[4 * i + 3] = qw * aw - qx * ax - qy * ay - qz * az;
            System.arraycopy(oldPosition, 3 * i, x, 3 * i, 3);
            System.arraycopy(oldRotation, 4 * i, r, 4 * i, 4);
            v[3 * i] = v[3 * i + 1] = v[3 * i + 2] = 0;
            w[3 * i] = w[3 * i + 1] = w[3 * i + 2] = 0;
        }
    }

    /**
     * UE's collision kinematic update (legacy {@code ChaosClothingSimulationSolver.cpp:338-357}): the frame at
     * {@code alpha} of the way from last frame's to this frame's (lerp, slerp), and the velocity and spin that took it
     * there over the substep. The frame before is kept for continuous collision.
     */
    void substep(float alpha, float dt) {
        for (int i = 0; i < count; i++) {
            System.arraycopy(x, 3 * i, lastX, 3 * i, 3);
            System.arraycopy(r, 4 * i, lastR, 4 * i, 4);
            for (int axis = 0; axis < 3; axis++) {
                float next = alpha * position[3 * i + axis] + (1 - alpha) * oldPosition[3 * i + axis];
                v[3 * i + axis] = (next - x[3 * i + axis]) / dt;
                x[3 * i + axis] = next;
            }
            slerp(oldRotation, rotation, 4 * i, alpha, r);
            // spin: the turn from the last substep's rotation to this one's, as axis × angle over the substep
            float ax = r[4 * i], ay = r[4 * i + 1], az = r[4 * i + 2], aw = r[4 * i + 3];
            float bx = -lastR[4 * i], by = -lastR[4 * i + 1], bz = -lastR[4 * i + 2], bw = lastR[4 * i + 3];
            float dx = aw * bx + ax * bw + ay * bz - az * by;
            float dy = aw * by - ax * bz + ay * bw + az * bx;
            float dz = aw * bz + ax * by - ay * bx + az * bw;
            float dw = aw * bw - ax * bx - ay * by - az * bz;
            if (dw < 0) {
                dx = -dx;
                dy = -dy;
                dz = -dz;
                dw = -dw;
            }
            float sine = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            float angle = 2 * (float) Math.atan2(sine, dw);
            if (sine > 1.0e-8f) {
                float k = angle / (sine * dt);
                w[3 * i] = dx * k;
                w[3 * i + 1] = dy * k;
                w[3 * i + 2] = dz * k;
            } else {
                w[3 * i] = w[3 * i + 1] = w[3 * i + 2] = 0;
            }
        }
    }

    /**
     * The signed distance from a simulation-space point to collider {@code c} where it is this substep, and the outward
     * normal there (simulation space) into {@code normal}.
     */
    float phi(int c, float px, float py, float pz, float[] normal) {
        float ox = px - x[3 * c], oy = py - x[3 * c + 1], oz = pz - x[3 * c + 2];
        if (still[c]) {
            // a block's box: along the simulation's axes, so its frame turns nothing
            return boxPhi(ox, oy, oz, size[4 * c], size[4 * c + 1], size[4 * c + 2], normal);
        }
        float qx = r[4 * c], qy = r[4 * c + 1], qz = r[4 * c + 2], qw = r[4 * c + 3];
        rotate(-qx, -qy, -qz, qw, ox, oy, oz, scratch);
        float distance = localPhi(c, scratch[0], scratch[1], scratch[2], normal);
        rotate(qx, qy, qz, qw, normal[0], normal[1], normal[2], normal);
        return distance;
    }

    /**
     * The signed distance from a simulation-space point to collider {@code c} where it is this frame (not mid-substep):
     * what a debug view asks to show which colliders the cloth is touching, per particle per collider per frame. Allocates
     * nothing; between steps, on the thread that reads the results.
     */
    public float distance(int c, float px, float py, float pz) {
        float ox = px - position[3 * c], oy = py - position[3 * c + 1], oz = pz - position[3 * c + 2];
        float qx = rotation[4 * c], qy = rotation[4 * c + 1], qz = rotation[4 * c + 2], qw = rotation[4 * c + 3];
        rotate(-qx, -qy, -qz, qw, ox, oy, oz, distanceLocal);
        return localPhi(c, distanceLocal[0], distanceLocal[1], distanceLocal[2], distanceNormal);
    }

    /** UE's {@code PhiWithNormal} of each shape, in its own frame. */
    float localPhi(int c, float px, float py, float pz, float[] normal) {
        return switch (kinds[c]) {
            case SPHERE -> towards(px, py, pz, normal) - size[4 * c];
            case CAPSULE -> {
                float h = size[4 * c + 1];
                // Chaos FCapsule: the nearest point of the axis segment
                float along = Math.clamp(py + h, 0f, 2 * h) - h;
                yield towards(px, py - along, pz, normal) - size[4 * c];
            }
            case BOX -> boxPhi(px, py, pz, size[4 * c], size[4 * c + 1], size[4 * c + 2], normal);
            case CONVEX -> {
                float scale = size[4 * c];
                yield convexPhi(convex[c], px / scale, py / scale, pz / scale, normal) * scale;
            }
            case TAPERED_CAPSULE -> taperedPhi(c, px, py, pz, normal);
            case EXTRUDED_TAPERED_CAPSULE -> extrudedTaperedPhi(c, px, py, pz, normal);
        };
    }

    /**
     * Chaos's {@code FTaperedCapsule::PhiWithNormal} ({@code TaperedCapsule.h:113-121}), its origin the +Y end and its
     * axis down to the -Y end: the nearest point of the axis segment, and the radius there lerped from one end's to the
     * other's. Not the hull's true distance on the cone's slope, which it reads a little off — Chaos's, so ours.
     */
    private float taperedPhi(int c, float px, float py, float pz, float[] normal) {
        float top = size[4 * c], bottom = size[4 * c + 1], h = size[4 * c + 2];
        float height = 2 * h;
        // along the axis from the origin (0, h, 0) towards (0, -h, 0)
        float along = Math.clamp(h - py, 0f, height);
        // UE_SMALL_NUMBER on a length in cm: 1e-10 blocks
        float radius = height > 1.0e-10f ? top + (bottom - top) * (along / height) : Math.max(top, bottom);
        return towards(px, py - (h - along), pz, normal) - radius;
    }

    /**
     * Chaos's {@code FExtrudedTaperedCapsule::PhiWithNormal} ({@code ExtrudedTaperedCapsule.h:72-81}): the nearest point
     * of the rectangle its axis sweeps along X, and the radius lerped along the axis between the two ends'.
     */
    private float extrudedTaperedPhi(int c, float px, float py, float pz, float[] normal) {
        float top = size[4 * c], bottom = size[4 * c + 1], h = size[4 * c + 2], halfWidth = size[4 * c + 3];
        float along = Math.clamp(py, -h, h);
        float across = Math.clamp(px, -halfWidth, halfWidth);
        float radius = h > 1.0e-10f ? bottom + (top - bottom) * (0.5f * (along / h) + 0.5f) : Math.max(top, bottom);
        return towards(px - across, py - along, pz, normal) - radius;
    }

    /** Whether collider {@code c} pushes only towards its +X side (a one-sided tapered capsule). */
    boolean oneSided(int c) {
        return kinds[c] == Kind.TAPERED_CAPSULE && size[4 * c + 3] != 0;
    }

    /**
     * UE's {@code ReflectOneSidedCollision} ({@code PerParticlePBDCollisionConstraint.cpp:27-42}) for collider {@code c}
     * where it is this substep: a push that would leave the particle behind the plane through the axis facing +X is
     * mirrored across that plane, so everything leaves on the +X side.
     *
     * @param normal the push's direction, simulation space; replaced with the mirrored one
     * @return the push's new length
     */
    float reflectOneSided(int c, float px, float py, float pz, float penetration, float[] normal) {
        float ox = px - x[3 * c], oy = py - x[3 * c + 1], oz = pz - x[3 * c + 2];
        float qx = r[4 * c], qy = r[4 * c + 1], qz = r[4 * c + 2], qw = r[4 * c + 3];
        rotate(-qx, -qy, -qz, qw, ox, oy, oz, reflectLocal);
        rotate(-qx, -qy, -qz, qw, normal[0], normal[1], normal[2], reflectNormal);
        // the plane through the axis, its normal the shape's +X: its origin end is (0, h, 0), on the plane
        float nx = reflectLocal[0] + penetration * reflectNormal[0];
        float ny = reflectLocal[1] + penetration * reflectNormal[1];
        float nz = reflectLocal[2] + penetration * reflectNormal[2];
        float split = nx;
        if (split >= 0) {
            return penetration;
        }
        nx -= 2 * split;
        float dx = nx - reflectLocal[0], dy = ny - reflectLocal[1], dz = nz - reflectLocal[2];
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        // UE_SMALL_NUMBER in cm: 1e-10 blocks
        if (length > 1.0e-10f) {
            dx /= length;
            dy /= length;
            dz /= length;
        } else {
            dx = dy = dz = 0;
        }
        rotate(qx, qy, qz, qw, dx, dy, dz, normal);
        return length;
    }

    /** The vector's length and, into {@code normal}, its direction — Chaos's {@code SafeNormalize}: X when too short. */
    private static float towards(float x, float y, float z, float[] normal) {
        float lengthSquared = x * x + y * y + z * z;
        // SafeNormalize's 1e-4 is in cm²
        if (lengthSquared < 1.0e-8f) {
            normal[0] = 1;
            normal[1] = normal[2] = 0;
            return 0;
        }
        float length = (float) Math.sqrt(lengthSquared);
        normal[0] = x / length;
        normal[1] = y / length;
        normal[2] = z / length;
        return length;
    }

    /** Chaos's {@code TAABB::PhiWithNormal} ({@code ChaosCore/AABB.h:166-210}) round the origin. */
    private static float boxPhi(float px, float py, float pz, float hx, float hy, float hz, float[] normal) {
        float maxX = px - hx, maxY = py - hy, maxZ = pz - hz;
        float minX = -hx - px, minY = -hy - py, minZ = -hz - pz;
        if (maxX <= 0 && maxY <= 0 && maxZ <= 0 && minX <= 0 && minY <= 0 && minZ <= 0) {
            float ax = Math.max(minX, maxX), ay = Math.max(minY, maxY), az = Math.max(minZ, maxZ);
            int axis;
            float phi;
            if (ax > ay) {
                axis = ax > az ? 0 : 2;
            } else {
                axis = ay > az ? 1 : 2;
            }
            phi = axis == 0 ? ax : axis == 1 ? ay : az;
            float sign =
                    switch (axis) {
                        case 0 -> maxX > minX ? 1 : -1;
                        case 1 -> maxY > minY ? 1 : -1;
                        default -> maxZ > minZ ? 1 : -1;
                    };
            normal[0] = axis == 0 ? sign : 0;
            normal[1] = axis == 1 ? sign : 0;
            normal[2] = axis == 2 ? sign : 0;
            return phi;
        }
        float nx = maxX > 0 ? maxX : minX > 0 ? -minX : 0;
        float ny = maxY > 0 ? maxY : minY > 0 ? -minY : 0;
        float nz = maxZ > 0 ? maxZ : minZ > 0 ? -minZ : 0;
        float phi = towards(nx, ny, nz, normal);
        // KINDA_SMALL_NUMBER in cm: on a face, the axis signs rather than a length too short to divide by
        if (phi < 1.0e-6f) {
            float sx = Math.signum(nx), sy = Math.signum(ny), sz = Math.signum(nz);
            float length = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (length > 0) {
                normal[0] = sx / length;
                normal[1] = sy / length;
                normal[2] = sz / length;
            }
        }
        return phi;
    }

    /**
     * Chaos's {@code FConvex::PhiWithNormalInternal}: inside, the nearest plane; outside, the distance to the nearest
     * point of the face whose plane is furthest out — not the hull's true nearest point near an edge, but Chaos's.
     */
    private float convexPhi(ClothConvex hull, float px, float py, float pz, float[] normal) {
        float[] planes = hull.planes;
        int best = 0;
        float bestPhi = -Float.MAX_VALUE;
        for (int f = 0; f < planes.length / 4; f++) {
            float d = planes[4 * f] * px + planes[4 * f + 1] * py + planes[4 * f + 2] * pz - planes[4 * f + 3];
            if (d > bestPhi) {
                bestPhi = d;
                best = f;
            }
        }
        normal[0] = planes[4 * best];
        normal[1] = planes[4 * best + 1];
        normal[2] = planes[4 * best + 2];
        if (bestPhi <= 0) {
            return bestPhi;
        }
        float ox = px - bestPhi * normal[0], oy = py - bestPhi * normal[1], oz = pz - bestPhi * normal[2];
        float closestDistance = Float.MAX_VALUE, cx = ox, cy = oy, cz = oz;
        for (int t = hull.faceStart[best]; t < hull.faceStart[best + 1]; t++) {
            System.arraycopy(hull.corners, 9 * t, corner, 0, 9);
            closestOnTriangle(ox, oy, oz, corner, scratch);
            float dx = scratch[0] - ox, dy = scratch[1] - oy, dz = scratch[2] - oz;
            float d = dx * dx + dy * dy + dz * dz;
            if (d < closestDistance) {
                closestDistance = d;
                cx = scratch[0];
                cy = scratch[1];
                cz = scratch[2];
            }
        }
        float dx = px - cx, dy = py - cy, dz = pz - cz;
        float phi = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (phi > 1.0e-10f) {
            normal[0] = dx / phi;
            normal[1] = dy / phi;
            normal[2] = dz / phi;
        }
        return phi;
    }

    // ---- continuous collision ----

    /** UE's {@code FindClosestIntersection} epsilon, 1e-4 cm */
    private static final float EPSILON = 1.0e-6f;
    /** Its nudge past a surface the march is creeping along, 1e-2 cm */
    private static final float NUDGE = 1.0e-4f;

    private final float[] startLocal = new float[3];
    private final float[] endLocal = new float[3];
    private final float[] marchNormal = new float[3];
    private final float[] endNormal = new float[3];

    /**
     * The first point where the particle's move from {@code start} (where it was, against where the collider was the
     * substep before) to {@code end} (where it is now, against where the collider is now) meets the collider grown by
     * {@code thickness} — Chaos's {@code FImplicitObject::FindClosestIntersection}, in the collider's own frame. Spheres
     * solve it exactly as Chaos's {@code TSphere} does; the other shapes march along the signed distance as Chaos's
     * default does (Chaos gives boxes and hulls their own raycasts; the answer is the same point to within the march's
     * tolerance).
     *
     * @param contact out: where, simulation space (this substep's frame); {@code normal} out: the shape's normal there
     */
    boolean intersect(
            int c,
            float sx,
            float sy,
            float sz,
            float ex,
            float ey,
            float ez,
            float thickness,
            float[] contact,
            float[] normal) {
        inverseFrame(lastX, lastR, c, sx, sy, sz, startLocal);
        inverseFrame(x, r, c, ex, ey, ez, endLocal);
        if (!findClosestIntersection(c, startLocal, endLocal, thickness, contact)) {
            return false;
        }
        localPhi(c, contact[0], contact[1], contact[2], normal);
        float qx = r[4 * c], qy = r[4 * c + 1], qz = r[4 * c + 2], qw = r[4 * c + 3];
        rotate(qx, qy, qz, qw, normal[0], normal[1], normal[2], normal);
        rotate(qx, qy, qz, qw, contact[0], contact[1], contact[2], contact);
        contact[0] += x[3 * c];
        contact[1] += x[3 * c + 1];
        contact[2] += x[3 * c + 2];
        return true;
    }

    private boolean findClosestIntersection(int c, float[] start, float[] end, float thickness, float[] out) {
        float phi = localPhi(c, start[0], start[1], start[2], marchNormal);
        if (Math.abs(phi - thickness) <= EPSILON) {
            // on the surface already: snapped onto it, as Chaos does
            out[0] = start[0] - marchNormal[0] * phi;
            out[1] = start[1] - marchNormal[1] * phi;
            out[2] = start[2] - marchNormal[2] * phi;
            return true;
        }
        float dx = end[0] - start[0], dy = end[1] - start[1], dz = end[2] - start[2];
        float lengthSquared = dx * dx + dy * dy + dz * dz;
        if (lengthSquared < EPSILON * EPSILON) {
            return false;
        }
        float endPhi = localPhi(c, end[0], end[1], end[2], endNormal);
        float mx = end[0], my = end[1], mz = end[2];
        if (Math.abs(endPhi - thickness) <= EPSILON) {
            float length = (float) Math.sqrt(lengthSquared);
            float dot = (dx * endNormal[0] + dy * endNormal[1] + dz * endNormal[2]) / length;
            if (Math.abs(dot) <= EPSILON) {
                // Chaos snaps with the start's normal and distance here
                out[0] = end[0] - marchNormal[0] * phi;
                out[1] = end[1] - marchNormal[1] * phi;
                out[2] = end[2] - marchNormal[2] * phi;
                return true;
            }
            float push = 2 * EPSILON * Math.signum(dot);
            mx += push * endNormal[0];
            my += push * endNormal[1];
            mz += push * endNormal[2];
        }
        return kinds[c] == Kind.SPHERE
                ? sphereIntersection(c, start, mx, my, mz, thickness, out)
                : march(c, start, mx, my, mz, thickness, out);
    }

    /** Chaos's {@code TSphere::FindClosestIntersectionImp}: the first crossing of the grown sphere along the segment. */
    private boolean sphereIntersection(int c, float[] s, float ex, float ey, float ez, float thickness, float[] out) {
        float dx = ex - s[0], dy = ey - s[1], dz = ez - s[2];
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length > 0) {
            dx /= length;
            dy /= length;
            dz /= length;
        }
        float projected = dx * s[0] + dy * s[1] + dz * s[2];
        float radius = size[4 * c] + thickness;
        float underRoot = projected * projected - (s[0] * s[0] + s[1] * s[1] + s[2] * s[2]) + radius * radius;
        if (underRoot < 0) {
            return false;
        }
        float t;
        if (underRoot == 0) {
            t = -projected;
            if (t < 0 || t > length) {
                return false;
            }
        } else {
            float root = (float) Math.sqrt(underRoot);
            float t1 = -projected + root, t2 = -projected - root;
            boolean ok1 = t1 >= 0 && t1 <= length, ok2 = t2 >= 0 && t2 <= length;
            if (!ok1 && !ok2) {
                return false;
            }
            t = ok1 && ok2 ? Math.min(t1, t2) : ok1 ? t1 : t2;
        }
        out[0] = s[0] + t * dx;
        out[1] = s[1] + t * dy;
        out[2] = s[2] + t * dz;
        return true;
    }

    /** Chaos's default {@code FindClosestIntersectionImp}: half-steps along the signed distance. */
    private boolean march(int c, float[] s, float ex, float ey, float ez, float thickness, float[] out) {
        float dx = ex - s[0], dy = ey - s[1], dz = ez - s[2];
        float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= length;
        dy /= length;
        dz /= length;
        float endPhi = localPhi(c, ex, ey, ez, endNormal);
        float px = s[0], py = s[1], pz = s[2];
        float phi = localPhi(c, px, py, pz, marchNormal);
        while (phi > thickness + EPSILON) {
            float step = (phi - thickness) * 0.5f;
            px += dx * step;
            py += dy * step;
            pz += dz * step;
            if (travelled(s, px, py, pz) > length) {
                return endContact(ex, ey, ez, endPhi, thickness, out);
            }
            if (phi - thickness < NUDGE) {
                px += dx * NUDGE;
                py += dy * NUDGE;
                pz += dz * NUDGE;
                if (travelled(s, px, py, pz) > length) {
                    return endContact(ex, ey, ez, endPhi, thickness, out);
                }
            }
            float next = localPhi(c, px, py, pz, marchNormal);
            if (next >= phi) {
                return endContact(ex, ey, ez, endPhi, thickness, out);
            }
            phi = next;
        }
        if (phi < thickness + EPSILON) {
            px += marchNormal[0] * (thickness - phi);
            py += marchNormal[1] * (thickness - phi);
            pz += marchNormal[2] * (thickness - phi);
        }
        out[0] = px;
        out[1] = py;
        out[2] = pz;
        return true;
    }

    private boolean endContact(float ex, float ey, float ez, float endPhi, float thickness, float[] out) {
        if (endPhi < thickness + EPSILON) {
            out[0] = ex + endNormal[0] * (thickness - endPhi);
            out[1] = ey + endNormal[1] * (thickness - endPhi);
            out[2] = ez + endNormal[2] * (thickness - endPhi);
            return true;
        }
        return false;
    }

    private static float travelled(float[] s, float px, float py, float pz) {
        float x = px - s[0], y = py - s[1], z = pz - s[2];
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    // ---- quaternion arithmetic on flat arrays, no objects ----

    private void inverseFrame(float[] positions, float[] rotations, int c, float px, float py, float pz, float[] out) {
        rotate(
                -rotations[4 * c],
                -rotations[4 * c + 1],
                -rotations[4 * c + 2],
                rotations[4 * c + 3],
                px - positions[3 * c],
                py - positions[3 * c + 1],
                pz - positions[3 * c + 2],
                out);
    }

    /** {@code q v q*} for a unit quaternion, into {@code out} (which may be the input's array). */
    static void rotate(float qx, float qy, float qz, float qw, float vx, float vy, float vz, float[] out) {
        float tx = 2 * (qy * vz - qz * vy), ty = 2 * (qz * vx - qx * vz), tz = 2 * (qx * vy - qy * vx);
        out[0] = vx + qw * tx + (qy * tz - qz * ty);
        out[1] = vy + qw * ty + (qz * tx - qx * tz);
        out[2] = vz + qw * tz + (qx * ty - qy * tx);
    }

    /** Shortest-path slerp from {@code a} to {@code b} at {@code offset}, normalised, into {@code out} at {@code offset}. */
    private static void slerp(float[] a, float[] b, int offset, float t, float[] out) {
        float ax = a[offset], ay = a[offset + 1], az = a[offset + 2], aw = a[offset + 3];
        float bx = b[offset], by = b[offset + 1], bz = b[offset + 2], bw = b[offset + 3];
        float cos = ax * bx + ay * by + az * bz + aw * bw;
        if (cos < 0) {
            cos = -cos;
            bx = -bx;
            by = -by;
            bz = -bz;
            bw = -bw;
        }
        float s0, s1;
        if (cos < 0.9999f) {
            float omega = (float) Math.acos(cos);
            float sin = (float) Math.sin(omega);
            s0 = (float) Math.sin((1 - t) * omega) / sin;
            s1 = (float) Math.sin(t * omega) / sin;
        } else {
            s0 = 1 - t;
            s1 = t;
        }
        float x = s0 * ax + s1 * bx, y = s0 * ay + s1 * by, z = s0 * az + s1 * bz, w = s0 * aw + s1 * bw;
        float length = (float) Math.sqrt(x * x + y * y + z * z + w * w);
        out[offset] = x / length;
        out[offset + 1] = y / length;
        out[offset + 2] = z / length;
        out[offset + 3] = w / length;
    }

    /** Ericson's closest point on a triangle given as nine floats, single precision, into {@code out}. */
    private static void closestOnTriangle(float px, float py, float pz, float[] t, float[] out) {
        float ax = t[0], ay = t[1], az = t[2], bx = t[3], by = t[4], bz = t[5], cx = t[6], cy = t[7], cz = t[8];
        float abx = bx - ax, aby = by - ay, abz = bz - az, acx = cx - ax, acy = cy - ay, acz = cz - az;
        float apx = px - ax, apy = py - ay, apz = pz - az;
        float d1 = abx * apx + aby * apy + abz * apz, d2 = acx * apx + acy * apy + acz * apz;
        if (d1 <= 0 && d2 <= 0) {
            set(out, ax, ay, az);
            return;
        }
        float bpx = px - bx, bpy = py - by, bpz = pz - bz;
        float d3 = abx * bpx + aby * bpy + abz * bpz, d4 = acx * bpx + acy * bpy + acz * bpz;
        if (d3 >= 0 && d4 <= d3) {
            set(out, bx, by, bz);
            return;
        }
        float vc = d1 * d4 - d3 * d2;
        if (vc <= 0 && d1 >= 0 && d3 <= 0) {
            float s = d1 / (d1 - d3);
            set(out, ax + s * abx, ay + s * aby, az + s * abz);
            return;
        }
        float cpx = px - cx, cpy = py - cy, cpz = pz - cz;
        float d5 = abx * cpx + aby * cpy + abz * cpz, d6 = acx * cpx + acy * cpy + acz * cpz;
        if (d6 >= 0 && d5 <= d6) {
            set(out, cx, cy, cz);
            return;
        }
        float vb = d5 * d2 - d1 * d6;
        if (vb <= 0 && d2 >= 0 && d6 <= 0) {
            float s = d2 / (d2 - d6);
            set(out, ax + s * acx, ay + s * acy, az + s * acz);
            return;
        }
        float va = d3 * d6 - d5 * d4;
        if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
            float s = (d4 - d3) / ((d4 - d3) + (d5 - d6));
            set(out, bx + s * (cx - bx), by + s * (cy - by), bz + s * (cz - bz));
            return;
        }
        float denominator = 1 / (va + vb + vc);
        float sv = vb * denominator, sw = vc * denominator;
        set(out, ax + abx * sv + acx * sw, ay + aby * sv + acy * sw, az + abz * sv + acz * sw);
    }

    private static void set(float[] out, float x, float y, float z) {
        out[0] = x;
        out[1] = y;
        out[2] = z;
    }
}
