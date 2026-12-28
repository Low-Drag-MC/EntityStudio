package com.lowdragmc.entitystudio.core.movement.sweep;

import org.joml.Vector3d;
import org.joml.Vector3fc;

/**
 * Moves a turned body through the blocks (doc 43): what {@code Entity.move} does for a body standing the world's way
 * up, for a body standing any other way.
 *
 * <p>The contract is vanilla's; the machinery is Unreal's. The modes are vanilla's integrators and read what
 * {@code Entity.move} reports, so this reports the same three things with the same meanings, measured against the
 * body's up instead of the world's: {@link Result#verticalCollision} when the part of the move along up was not all
 * made, {@link Result#onGround} when that part was going down ({@code verticalCollisionBelow}), and
 * {@link Result#horizontalCollision} when the part across up was not all made. It steps up when vanilla would (blocked
 * sideways while on the ground or landing), as far as the body's step height.
 *
 * <p>How it gets there is Unreal Mover's ({@code MovementUtils}, {@code GroundMovementUtils}):
 * <ul>
 *   <li>{@code TrySafeMoveUpdatedComponent} — sweep; a box that starts inside something is first
 *       pushed out along the least overlap ({@code ComputePenetrationAdjustment}) and the move tried
 *       once more;</li>
 *   <li>{@code TryMoveToSlideAlongSurface} with {@code ComputeTwoWallAdjustedDelta} — what is left
 *       of a blocked move goes along the surface, and along the crease when a second one stops it;
 *       at most three sweeps, which is Unreal's count and is what vanilla's three axes amount to;</li>
 *   <li>{@code TryMoveToStepUp} — up by the step height, across, back down, kept only if it lands
 *       on something walkable and got further than not stepping did.</li>
 * </ul>
 *
 * <p>No pull-back. Unreal leaves a gap of a centimetre or so after every blocked sweep and keeps its walking body
 * hovering two above the floor, then finds the floor again with a separate query; that is its walking mode's
 * arrangement, and ours has none of it: it presses into the ground every tick and reads the contact, as vanilla does.
 * The sweep here is exact ({@link BoxCast}), so the box ends touching and the next sweep starts from touching.
 *
 * <p>Everything is relative to wherever the caller measures from, in doubles.
 */
public final class OrientedMover {

    /** Unreal's {@code MaxWalkSlopeCosine}: steeper than about 44.8° is not ground. */
    public static final double WALKABLE_COSINE = 0.71;
    /** Unreal's {@code ComputePenetrationAdjustment} margin, 0.125 cm, in blocks. */
    private static final double PENETRATION_MARGIN = 0.00125;
    /** Unreal's overlap-test inflation in {@code TryMoveToResolvePenetration}, 0.1 cm. */
    private static final double PENETRATION_INFLATION = 0.001;
    /** Unreal's {@code SMALL_MOVE_DISTANCE}, 1e-3 cm: a slide shorter than this is not worth a sweep. */
    private static final double SMALL_MOVE = 1.0E-5;
    /** Unreal's two-wall nudge, 0.01 cm, off the same wall hit twice. */
    private static final double SAME_WALL_NUDGE = 1.0E-4;
    /** How different a part of the move has to be to count as not made — vanilla's {@code Mth.equal}. */
    private static final double MADE = 1.0E-5;
    /** How much of a face's normal has to be along up for it to face up at all. */
    private static final double MIN_LEAN = 1.0E-3;
    /** How many leaning walls a step slides down on its way back to the ground. */
    private static final int STEP_SLIDES = 2;

    private OrientedMover() {}

    /** What a move did — {@code Entity.move}'s answer, against the body's up. */
    public static final class Result {
        /** What actually moved, in the caller's coordinates. */
        public double mx;

        public double my;
        public double mz;
        public boolean horizontalCollision;
        public boolean verticalCollision;
        public boolean onGround;
        /** Whether the move went over a step to get where it did. */
        public boolean steppedUp;
        /** The surface it stands on, when {@link #onGround} and it was found — the impact normal. */
        public double groundX;

        public double groundY;
        public double groundZ;

        void reset() {
            mx = my = mz = 0.0;
            horizontalCollision = verticalCollision = onGround = steppedUp = false;
            groundX = groundY = groundZ = 0.0;
        }
    }

    /**
     * Moves {@code box} by {@code (dx, dy, dz)} through {@code world}, leaving it where it got to.
     *
     * @param stepHeight  how high a step it climbs without jumping — vanilla's {@code maxUpStep}
     * @param wasOnGround whether it stood on something before this move — vanilla's condition for
     *                    trying a step at all
     */
    public static void move(
            OrientedBox box,
            BoxList world,
            double dx,
            double dy,
            double dz,
            double stepHeight,
            boolean wasOnGround,
            Result out) {
        out.reset();
        Scratch s = SCRATCH.get();
        double startX = box.x;
        double startY = box.y;
        double startZ = box.z;
        s.start.set(box);

        // collide: move, slide what is left along what stopped it
        s.floor.reset();
        s.firstCanStepUpOn = true;
        s.obstacleSeen = false;
        s.steepSeen = false;
        boolean floorFound = safeMoveAndSlide(box, world, dx, dy, dz, s, true);

        double ux = box.upX();
        double uy = box.upY();
        double uz = box.upZ();
        double askedUp = dx * ux + dy * uy + dz * uz;
        double madeUp = (box.x - startX) * ux + (box.y - startY) * uy + (box.z - startZ) * uz;
        boolean blockedAlongUp = Math.abs(askedUp - madeUp) > MADE;

        // step up when vanilla would (blocked across up, while on the ground or landing), but not onto what stopped
        // the move if that may not be stepped onto (Unreal's TryMoveToStepUp asks it of the move's hit first)
        if (stepHeight > 0.0
                && (wasOnGround || (blockedAlongUp && askedUp < 0.0))
                && !madeAcross(box, startX, startY, startZ, dx, dy, dz)
                && s.firstCanStepUpOn) {
            s.stepped.set(s.start);
            if (stepUp(s.stepped, world, dx, dy, dz, askedUp, stepHeight, s)
                    && Math.sqrt(acrossSq(s.stepped, startX, startY, startZ))
                            > Math.sqrt(acrossSq(box, startX, startY, startZ)) + (s.stepSlid ? MADE : 0.0)) {
                box.set(s.stepped);
                out.steppedUp = true;
                floorFound = true;
                s.floor.set(s.stepFloor);
            }
        }

        out.mx = box.x - startX;
        out.my = box.y - startY;
        out.mz = box.z - startZ;
        madeUp = out.mx * ux + out.my * uy + out.mz * uz;
        out.verticalCollision = Math.abs(askedUp - madeUp) > MADE;
        // on a floor, even one that fell away as fast as the move pressed down; or held up by something else, but not
        // while it slides down a face too steep to stand on (wedged between two of them it is held)
        out.onGround =
                askedUp < 0.0 && (floorFound || out.verticalCollision && (!s.steepSeen || Math.abs(madeUp) <= MADE));
        out.horizontalCollision = !madeAcross(box, startX, startY, startZ, dx, dy, dz);
        if (out.onGround && floorFound) {
            out.groundX = s.floor.nx;
            out.groundY = s.floor.ny;
            out.groundZ = s.floor.nz;
        }
    }

    /**
     * Unreal's {@code TrySafeMoveUpdatedComponent} and then its slide, with the two-wall adjustment:
     * at most three sweeps.
     *
     * @return whether a walkable surface stopped part of the move — the floor it ends on
     */
    private static boolean safeMoveAndSlide(
            OrientedBox box, BoxList world, double dx, double dy, double dz, Scratch s, boolean recordFloor) {
        SweepHit hit = s.hit;
        boolean floor = false;
        if (!safeMove(box, world, dx, dy, dz, hit, s)) {
            return false;
        }
        floor |= recordFloor && noteHit(box, hit, dx, dy, dz, s);
        boolean steep = !floor && tooSteep(box, hit);
        boolean anySteep = steep;
        double left = 1.0 - hit.time;
        double askedX = dx;
        double askedY = dy;
        double askedZ = dz;
        // what is left, along the surface
        double[] slide = s.slide;
        if (floor || steep) {
            if (floor) {
                alongFloor(box, hit, dx, dy, dz, slide);
            } else {
                downSteep(box, hit, dx, dy, dz, slide);
            }
            dx = slide[0];
            dy = slide[1];
            dz = slide[2];
            slide[0] *= left;
            slide[1] *= left;
            slide[2] *= left;
        } else {
            planeProject(dx, dy, dz, hit, left, slide);
        }
        if (slide[0] * dx + slide[1] * dy + slide[2] * dz <= 0.0 || nearlyZero(slide)) {
            return floor;
        }
        s.firstNormal[0] = hit.nx;
        s.firstNormal[1] = hit.ny;
        s.firstNormal[2] = hit.nz;
        double slideX = slide[0];
        double slideY = slide[1];
        double slideZ = slide[2];
        if (!safeMove(box, world, slideX, slideY, slideZ, hit, s)) {
            return floor;
        }
        boolean secondFloor = recordFloor && noteHit(box, hit, slideX, slideY, slideZ, s);
        boolean secondSteep = !secondFloor && tooSteep(box, hit);
        anySteep |= secondSteep;
        // a floor and a face too steep to stand on: along the two, however wide they stand open. On past the crease the
        // move would be up the steep one
        boolean crease = floor && secondSteep || steep && secondFloor;
        if (secondFloor && !floor) {
            // a wall first and then the ground: the same, along both
            floor = true;
            if (steep) {
                // of the move itself: what pressed it down slid it out from the wall
                alongFloor(box, hit, askedX * left, askedY * left, askedZ * left, slide);
            } else {
                alongFloor(box, hit, slideX, slideY, slideZ, slide);
                // it runs along both, and off the first a hair, or that is hit forever
                slide[0] += s.firstNormal[0] * SAME_WALL_NUDGE;
                slide[1] += s.firstNormal[1] * SAME_WALL_NUDGE;
                slide[2] += s.firstNormal[2] * SAME_WALL_NUDGE;
            }
            dx = slideX = slide[0];
            dy = slideY = slide[1];
            dz = slideZ = slide[2];
        }
        twoWall(slideX, slideY, slideZ, hit, s.firstNormal, crease, dx, dy, dz, slide);
        if (anySteep && !floor) {
            limitRise(box, askedX, askedY, askedZ, left * (1.0 - hit.time), slide);
        }
        if (nearlyZero(slide) || slide[0] * dx + slide[1] * dy + slide[2] * dz <= 0.0) {
            return floor;
        }
        slideX = slide[0];
        slideY = slide[1];
        slideZ = slide[2];
        if (safeMove(box, world, slideX, slideY, slideZ, hit, s)) {
            floor |= recordFloor && noteHit(box, hit, slideX, slideY, slideZ, s);
        }
        return floor;
    }

    /**
     * A hit of the move itself: the floor, noted, if it is one — or, the first that is not, what stopped the move, whose
     * step-up answer a step asks first (Unreal's {@code TryMoveToStepUp} asks its move's hit; its walk does not hit the
     * floor it moves along, this one's gravity does).
     */
    private static boolean noteHit(OrientedBox box, SweepHit hit, double dx, double dy, double dz, Scratch s) {
        if (noteFloor(box, hit, dx, dy, dz, s)) {
            // met only as the move ended, it stopped none of it: a body as far over the ground as it was asked to look
            return (1.0 - hit.time) * Math.sqrt(dx * dx + dy * dy + dz * dz) > MADE;
        }
        s.steepSeen |= tooSteep(box, hit);
        if (!s.obstacleSeen) {
            s.obstacleSeen = true;
            s.firstCanStepUpOn = hit.canStepUpOn;
        }
        return false;
    }

    /**
     * Whether what was hit faces up, but not enough to stand on: a body is stopped by it and slides down it, and neither
     * walks nor is pushed up it. The world's own blocks never are: to a body standing off their axes every face of theirs
     * leans, and it gets over their edges by sliding.
     */
    private static boolean tooSteep(OrientedBox box, SweepHit hit) {
        if (hit.turn == null && !hit.exactNormal) {
            return false;
        }
        double up = hit.nx * box.upX() + hit.ny * box.upY() + hit.nz * box.upZ();
        return up > MIN_LEAN && up < WALKABLE_COSINE;
    }

    /**
     * One sweep, leaving the box where it got to — Unreal's {@code TrySafeMoveUpdatedComponent}.
     *
     * @return whether something stopped it, with {@code hit} saying what
     */
    private static boolean safeMove(
            OrientedBox box, BoxList world, double dx, double dy, double dz, SweepHit hit, Scratch s) {
        hit.reset();
        if (!world.sweep(box, dx, dy, dz, hit)) {
            box.offset(dx, dy, dz);
            return false;
        }
        if (hit.startPenetrating) {
            // out along the least overlap, then the move once more — Unreal tries exactly once
            if (!resolvePenetration(box, world, hit, s)) {
                return true; // stuck: stays where it is, and says so
            }
            hit.reset();
            if (!world.sweep(box, dx, dy, dz, hit)) {
                box.offset(dx, dy, dz);
                return false;
            }
            if (hit.startPenetrating) {
                return true;
            }
        }
        box.offset(dx * hit.time, dy * hit.time, dz * hit.time);
        return true;
    }

    /**
     * Unreal's {@code TryMoveToResolvePenetration}: out by the least overlap and a little more; if
     * that spot is clear, put the box there, otherwise sweep it there, ignoring what it is leaving.
     */
    private static boolean resolvePenetration(OrientedBox box, BoxList world, SweepHit hit, Scratch s) {
        double distance = Math.max(hit.depth, 0.0) + PENETRATION_MARGIN;
        double ax = hit.nx * distance;
        double ay = hit.ny * distance;
        double az = hit.nz * distance;
        OrientedBox probe = s.probe.set(box).offset(ax, ay, az);
        probe.e0 += PENETRATION_INFLATION;
        probe.e1 += PENETRATION_INFLATION;
        probe.e2 += PENETRATION_INFLATION;
        SweepHit test = s.test;
        test.reset();
        if (!world.sweep(probe, 0.0, 0.0, 0.0, test)) {
            box.offset(ax, ay, az);
            return true;
        }
        // not clear: sweep there, and let the boxes it is moving out of go
        test.reset();
        if (!sweepIgnoringExits(box, world, ax, ay, az, test)) {
            box.offset(ax, ay, az);
            return true;
        }
        if (test.startPenetrating) {
            return false;
        }
        box.offset(ax * test.time, ay * test.time, az * test.time);
        return test.time > 0.0;
    }

    /**
     * A sweep that does not count a box it starts inside when the move takes it out of that box —
     * Unreal's ignore rule for initial overlaps ({@code ShouldIgnoreHitResult}).
     */
    private static boolean sweepIgnoringExits(
            OrientedBox box, BoxList world, double dx, double dy, double dz, SweepHit out) {
        SweepHit probe = EXIT_PROBE.get();
        boolean touched = false;
        for (int i = 0; i < world.size(); i++) {
            if (!BoxCast.cast(
                    box,
                    dx,
                    dy,
                    dz,
                    world.minX(i),
                    world.minY(i),
                    world.minZ(i),
                    world.maxX(i),
                    world.maxY(i),
                    world.maxZ(i),
                    probe)) {
                continue;
            }
            if (probe.startPenetrating && probe.nx * dx + probe.ny * dy + probe.nz * dz > 0.0) {
                continue; // moving out of it
            }
            if (!touched || probe.startPenetrating || (!out.startPenetrating && probe.time < out.time)) {
                out.set(probe);
                touched = true;
            }
        }
        for (TurnedBoxes turned : world.turned()) {
            if (turned.sweep(box, dx, dy, dz, true, probe)
                    && (!touched || probe.startPenetrating || (!out.startPenetrating && probe.time < out.time))) {
                out.set(probe);
                touched = true;
            }
        }
        probe.turn = null;
        ObstacleSource extra = world.extra();
        if (extra != null
                && extra.sweep(box, dx, dy, dz, true, probe)
                && (!touched || probe.startPenetrating || (!out.startPenetrating && probe.time < out.time))) {
            out.set(probe);
            touched = true;
        }
        return touched;
    }

    /**
     * Unreal's {@code TryMoveToStepUp}, under vanilla's rule for when to try: up by the step, across
     * by what the move asked across, then down again as far as it went up and as far as the move
     * asked down. Kept only when the down sweep lands on something walkable no higher than the step.
     */
    private static boolean stepUp(
            OrientedBox box,
            BoxList world,
            double dx,
            double dy,
            double dz,
            double askedUp,
            double stepHeight,
            Scratch s) {
        double ux = box.upX();
        double uy = box.upY();
        double uz = box.upZ();
        double startUp = box.x * ux + box.y * uy + box.z * uz;
        SweepHit hit = s.stepHit;
        // UP
        hit.reset();
        if (world.sweep(box, ux * stepHeight, uy * stepHeight, uz * stepHeight, hit)) {
            if (hit.startPenetrating) {
                return false;
            }
            box.offset(ux * stepHeight * hit.time, uy * stepHeight * hit.time, uz * stepHeight * hit.time);
        } else {
            box.offset(ux * stepHeight, uy * stepHeight, uz * stepHeight);
        }
        double risen = box.x * ux + box.y * uy + box.z * uz - startUp;
        if (risen <= MADE) {
            return false; // no room above
        }
        // ACROSS: the part of the move across up, sliding along what stops it
        double ax = dx - askedUp * ux;
        double ay = dy - askedUp * uy;
        double az = dz - askedUp * uz;
        safeMoveAndSlide(box, world, ax, ay, az, s, false);
        // DOWN: back as far as it rose, and as far down as the move itself asked; down a wall that leans, met on the
        // way
        double down = risen + Math.max(0.0, -askedUp);
        double sx = -ux * down;
        double sy = -uy * down;
        double sz = -uz * down;
        s.stepSlid = false;
        for (int slides = 0; ; slides++) {
            hit.reset();
            if (!world.sweep(box, sx, sy, sz, hit)) {
                return false; // nothing to land on: that is a ledge, not a step
            }
            if (hit.startPenetrating) {
                return false;
            }
            box.offset(sx * hit.time, sy * hit.time, sz * hit.time);
            impactNormal(hit, -ux, -uy, -uz, s.impact);
            double walkable = s.impact[0] * ux + s.impact[1] * uy + s.impact[2] * uz;
            if (walkable >= WALKABLE_COSINE) {
                break;
            }
            if (slides == STEP_SLIDES || !tooSteep(box, hit)) {
                return false;
            }
            s.stepSlid = true;
            down *= 1.0 - hit.time;
            double facing = hit.nx * ux + hit.ny * uy + hit.nz * uz;
            double along = down / (1.0 - facing * facing);
            sx = (hit.nx * facing - ux) * along;
            sy = (hit.ny * facing - uy) * along;
            sz = (hit.nz * facing - uz) * along;
        }
        double rise = box.x * ux + box.y * uy + box.z * uz - startUp;
        if (rise > stepHeight + MADE) {
            return false;
        }
        // Unreal: no step up onto a surface it may not step up onto
        if (rise > MADE && !hit.canStepUpOn) {
            return false;
        }
        s.stepFloor.set(hit);
        s.stepFloor.nx = s.impact[0];
        s.stepFloor.ny = s.impact[1];
        s.stepFloor.nz = s.impact[2];
        return true;
    }

    /**
     * Keeps the surface a sweep ended on when it is ground, as its impact normal.
     *
     * @return whether it was
     */
    private static boolean noteFloor(OrientedBox box, SweepHit hit, double dx, double dy, double dz, Scratch s) {
        impactNormal(hit, dx, dy, dz, s.impact);
        double walkable = s.impact[0] * box.upX() + s.impact[1] * box.upY() + s.impact[2] * box.upZ();
        if (walkable < WALKABLE_COSINE) {
            return false;
        }
        s.floor.set(hit);
        s.floor.nx = s.impact[0];
        s.floor.ny = s.impact[1];
        s.floor.nz = s.impact[2];
        return true;
    }

    /**
     * The face of the block that was hit — Unreal's {@code ImpactNormal}, as Chaos picks it for a box
     * ({@code FindGeometryOpposingNormal}): of the block's faces the contact touches, the one most against the
     * direction of the sweep. A box swept sideways into the top edge of a step touches the step's front face, not its
     * top; swept down onto the same edge, its top.
     */
    public static void impactNormal(SweepHit hit, double dx, double dy, double dz, double[] out) {
        out[0] = hit.nx;
        out[1] = hit.ny;
        out[2] = hit.nz;
        if (hit.exactNormal) {
            return; // a rigid body's surface is its own normal already
        }
        if (hit.turn != null) {
            // the faces lie along the turned box's own axes: picked there
            Vector3d normal = hit.turn.transformInverse(new Vector3d(hit.nx, hit.ny, hit.nz));
            Vector3d along = hit.turn.transformInverse(new Vector3d(dx, dy, dz));
            opposingFace(normal.x, normal.y, normal.z, along.x, along.y, along.z, out);
            hit.turn.transform(normal.set(out[0], out[1], out[2]));
            out[0] = normal.x;
            out[1] = normal.y;
            out[2] = normal.z;
            return;
        }
        opposingFace(hit.nx, hit.ny, hit.nz, dx, dy, dz, out);
    }

    /** Whether what a sweep down {@code up} met is ground: a face it could walk on. */
    static boolean isWalkable(SweepHit hit, Vector3fc up) {
        double[] face = new double[3];
        impactNormal(hit, -up.x(), -up.y(), -up.z(), face);
        return face[0] * up.x() + face[1] * up.y() + face[2] * up.z() >= WALKABLE_COSINE;
    }

    private static void opposingFace(double nx, double ny, double nz, double dx, double dy, double dz, double[] out) {
        double best = Double.POSITIVE_INFINITY;
        double[] n = {nx, ny, nz};
        out[0] = nx;
        out[1] = ny;
        out[2] = nz;
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(n[axis]) <= 1.0E-4) {
                continue;
            }
            double sign = Math.signum(n[axis]);
            double against = (axis == 0 ? dx : axis == 1 ? dy : dz) * sign;
            if (against < best) {
                best = against;
                out[0] = axis == 0 ? sign : 0.0;
                out[1] = axis == 1 ? sign : 0.0;
                out[2] = axis == 2 ? sign : 0.0;
            }
        }
    }

    /**
     * Unreal's {@code ComputeGroundMovementDelta}: on ground, a move goes as far across as it asked and up or down with
     * the ground. What pressed it into the ground is spent there: slid along the ground instead, a body standing on a
     * deck that leans would creep down it. The ground is the plane the two touch in, which is not the floor's own face
     * where the body rests on the edge of one; resting on an edge that plane is too steep at, it slides over it.
     */
    private static void alongFloor(OrientedBox box, SweepHit hit, double dx, double dy, double dz, double[] out) {
        double ux = box.upX();
        double uy = box.upY();
        double uz = box.upZ();
        double facing = ux * hit.nx + uy * hit.ny + uz * hit.nz;
        if (facing < WALKABLE_COSINE) {
            planeProject(dx, dy, dz, hit, 1.0, out);
            return;
        }
        double along = dx * ux + dy * uy + dz * uz;
        double ax = dx - ux * along;
        double ay = dy - uy * along;
        double az = dz - uz * along;
        double rise = -(ax * hit.nx + ay * hit.ny + az * hit.nz) / facing;
        out[0] = ax + ux * rise;
        out[1] = ay + uy * rise;
        out[2] = az + uz * rise;
    }

    /**
     * A move stopped by a face too steep to stand on ({@link #tooSteep}): what goes across is stopped as by a wall, what
     * goes down slides down it, and none of it is turned up. Unreal's walk takes such a face for a wall
     * ({@code SlideAlongSurface}), and its fall never slides higher than it was going ({@code HandleSlopeBoosting}).
     */
    private static void downSteep(OrientedBox box, SweepHit hit, double dx, double dy, double dz, double[] out) {
        double ux = box.upX();
        double uy = box.upY();
        double uz = box.upZ();
        double facing = ux * hit.nx + uy * hit.ny + uz * hit.nz;
        double along = dx * ux + dy * uy + dz * uz;
        double ax = dx - ux * along;
        double ay = dy - uy * along;
        double az = dz - uz * along;
        // the face's normal, laid across up
        double nx = hit.nx - ux * facing;
        double ny = hit.ny - uy * facing;
        double nz = hit.nz - uz * facing;
        double into = Math.min(0.0, ax * nx + ay * ny + az * nz) / (nx * nx + ny * ny + nz * nz);
        ax -= nx * into;
        ay -= ny * into;
        az -= nz * into;
        double off = Math.min(0.0, along) * facing;
        out[0] = ax + ux * along - hit.nx * off;
        out[1] = ay + uy * along - hit.ny * off;
        out[2] = az + uz * along - hit.nz * off;
    }

    /** Holds what is left of a move to rising no more than {@code fraction} of the move asked. */
    private static void limitRise(OrientedBox box, double dx, double dy, double dz, double fraction, double[] slide) {
        double rise = slide[0] * box.upX() + slide[1] * box.upY() + slide[2] * box.upZ();
        double allowed = Math.max(0.0, dx * box.upX() + dy * box.upY() + dz * box.upZ()) * fraction;
        if (rise > allowed + SMALL_MOVE) {
            double kept = allowed / rise;
            slide[0] *= kept;
            slide[1] *= kept;
            slide[2] *= kept;
        }
    }

    /** Unreal's {@code ComputeSlideDelta}: what is left of the move, in the plane of the surface. */
    private static void planeProject(double dx, double dy, double dz, SweepHit hit, double fraction, double[] out) {
        double along = dx * hit.nx + dy * hit.ny + dz * hit.nz;
        out[0] = (dx - hit.nx * along) * fraction;
        out[1] = (dy - hit.ny * along) * fraction;
        out[2] = (dz - hit.nz * along) * fraction;
    }

    /**
     * Unreal's {@code ComputeTwoWallAdjustedDelta}: stopped by a second surface while sliding along
     * the first — along the crease between them when they close in or {@code crease} says so, otherwise along the second.
     */
    private static void twoWall(
            double dx,
            double dy,
            double dz,
            SweepHit hit,
            double[] oldNormal,
            boolean crease,
            double desiredX,
            double desiredY,
            double desiredZ,
            double[] out) {
        double remaining = 1.0 - hit.time;
        double dot = oldNormal[0] * hit.nx + oldNormal[1] * hit.ny + oldNormal[2] * hit.nz;
        if (crease || dot <= 0.0) {
            // a crease of ninety degrees or less: along it
            double cx = hit.ny * oldNormal[2] - hit.nz * oldNormal[1];
            double cy = hit.nz * oldNormal[0] - hit.nx * oldNormal[2];
            double cz = hit.nx * oldNormal[1] - hit.ny * oldNormal[0];
            double length = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (length < 1.0E-9) {
                out[0] = out[1] = out[2] = 0.0;
                return;
            }
            cx /= length;
            cy /= length;
            cz /= length;
            double along = (dx * cx + dy * cy + dz * cz) * remaining;
            out[0] = cx * along;
            out[1] = cy * along;
            out[2] = cz * along;
            return;
        }
        planeProject(dx, dy, dz, hit, remaining, out);
        if (out[0] * desiredX + out[1] * desiredY + out[2] * desiredZ <= 0.0) {
            out[0] = out[1] = out[2] = 0.0;
        } else if (Math.abs(dot - 1.0) < 1.0E-4) {
            // the same wall again: off it a hair, or it is hit forever
            out[0] += hit.nx * SAME_WALL_NUDGE;
            out[1] += hit.ny * SAME_WALL_NUDGE;
            out[2] += hit.nz * SAME_WALL_NUDGE;
        }
    }

    private static boolean nearlyZero(double[] v) {
        return Math.abs(v[0]) <= SMALL_MOVE && Math.abs(v[1]) <= SMALL_MOVE && Math.abs(v[2]) <= SMALL_MOVE;
    }

    /** Whether the part of the move across up was all made — vanilla's two {@code Mth.equal}s. */
    private static boolean madeAcross(
            OrientedBox box, double startX, double startY, double startZ, double dx, double dy, double dz) {
        double[] a = box.axes;
        double mx = box.x - startX;
        double my = box.y - startY;
        double mz = box.z - startZ;
        for (int axis = 0; axis < 3; axis += 2) {
            double ax = a[axis * 3];
            double ay = a[axis * 3 + 1];
            double az = a[axis * 3 + 2];
            double asked = dx * ax + dy * ay + dz * az;
            double made = mx * ax + my * ay + mz * az;
            if (Math.abs(asked - made) > MADE) {
                return false;
            }
        }
        return true;
    }

    /** How far across up the box has got from the start, squared. */
    private static double acrossSq(OrientedBox box, double startX, double startY, double startZ) {
        double mx = box.x - startX;
        double my = box.y - startY;
        double mz = box.z - startZ;
        double along = mx * box.upX() + my * box.upY() + mz * box.upZ();
        double hx = mx - along * box.upX();
        double hy = my - along * box.upY();
        double hz = mz - along * box.upZ();
        return hx * hx + hy * hy + hz * hz;
    }

    /** Per thread: the solver runs on whichever thread ticks the entity. */
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static final ThreadLocal<SweepHit> EXIT_PROBE = ThreadLocal.withInitial(SweepHit::new);

    private static final class Scratch {
        final OrientedBox start = new OrientedBox();
        final OrientedBox stepped = new OrientedBox();
        final OrientedBox probe = new OrientedBox();
        final SweepHit hit = new SweepHit();
        final SweepHit test = new SweepHit();
        final SweepHit stepHit = new SweepHit();
        final SweepHit floor = new SweepHit();
        final SweepHit stepFloor = new SweepHit();
        final double[] slide = new double[3];
        final double[] firstNormal = new double[3];
        final double[] impact = new double[3];
        /** whether the first thing that stopped the move, not the floor, may be stepped up onto — and whether one did */
        boolean firstCanStepUpOn = true;

        boolean obstacleSeen;
        /** whether something stopped the move that faces up and is too steep to stand on */
        boolean steepSeen;
        /** whether a step came back down along a wall, which may be to where it began: it has to have got further */
        boolean stepSlid;
    }
}
