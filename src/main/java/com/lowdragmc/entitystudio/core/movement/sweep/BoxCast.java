package com.lowdragmc.entitystudio.core.movement.sweep;

/**
 * <b>A turned box swept along a straight line against a box that is not turned</b> — a body standing
 * on a wall against the blocks around it (doc 43, R9.4). Exact, not iterated: the separating-axis
 * test extended to time (Eberly, <i>Dynamic Collision Detection using Oriented Bounding Boxes</i>).
 *
 * <p>Two convex boxes are apart exactly when some axis separates their projections, and for a pair
 * of boxes fifteen axes are enough to look at — the three face normals of each, and the nine cross
 * products of an edge of one with an edge of the other. Along any one axis, a box moving at constant
 * velocity overlaps the other for one interval of time; the boxes overlap when every axis does, so
 * the first touch is the latest of the intervals' starts, provided it comes before the earliest end.
 * The axis that set it is the contact normal. And a box already overlapping at the start is pushed
 * out along the axis it overlaps least on — the minimum translation, which is what Unreal's
 * {@code ComputePenetrationAdjustment} is handed.
 *
 * <p>⚠️ <b>Touching is not overlapping.</b> A sweep stops where the faces meet, and two boxes no
 * deeper into each other than {@link #SKIN} are touching: a body resting on a floor slides along it,
 * and leaves it, without being reported as inside it — vanilla's collider draws the line in the same
 * place, with the same epsilon ({@code Shapes.collide}). Only closing on a touching box is a touch.
 *
 * <p>Pure arithmetic in doubles; the caller measures from wherever it likes, and small numbers are
 * the caller's to arrange (a sweep measures from where the body starts).
 */
public final class BoxCast {

    /** How close counts as touching rather than overlapping, blocks — vanilla's {@code 1.0E-7}. */
    public static final double SKIN = 1.0E-7;

    /** Below this an axis is not moving along, or a cross product is no axis at all. */
    private static final double EPSILON = 1.0E-12;

    private BoxCast() {}

    /**
     * Sweeps {@code box} by {@code (dx, dy, dz)} against the box {@code [min, max]}.
     *
     * @return whether it touches it anywhere along the sweep; when it does, {@code out} says where —
     *         or, when it was inside it before moving, which way is out and how far
     */
    public static boolean cast(
            OrientedBox box,
            double dx,
            double dy,
            double dz,
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ,
            SweepHit out) {
        Axes state = AXES.get();
        state.begin(box, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ);
        double[] a = box.axes;
        // the box that is not turned: its faces
        if (!state.test(1.0, 0.0, 0.0) || !state.test(0.0, 1.0, 0.0) || !state.test(0.0, 0.0, 1.0)) {
            return false;
        }
        // the turned box's faces
        for (int i = 0; i < 3; i++) {
            if (!state.test(a[i * 3], a[i * 3 + 1], a[i * 3 + 2])) {
                return false;
            }
        }
        // an edge of each: the turned box's axis crossed with each world axis
        for (int i = 0; i < 3; i++) {
            double ax = a[i * 3];
            double ay = a[i * 3 + 1];
            double az = a[i * 3 + 2];
            // × x = (0, az, -ay); × y = (-az, 0, ax); × z = (ay, -ax, 0)
            if (!state.testCross(0.0, az, -ay) || !state.testCross(-az, 0.0, ax) || !state.testCross(ay, -ax, 0.0)) {
                return false;
            }
        }
        return state.finish(out);
    }

    /** Scratch per thread: the solver runs on whichever thread ticks the entity. */
    private static final ThreadLocal<Axes> AXES = ThreadLocal.withInitial(Axes::new);

    /** The running intersection of every axis's interval, and the least overlap at the start. */
    private static final class Axes {
        private OrientedBox box;
        private double dx;
        private double dy;
        private double dz;
        /** The static box's centre, relative to the moving one's, and its half extents. */
        private double cx;

        private double cy;
        private double cz;
        private double hx;
        private double hy;
        private double hz;

        private double first;
        private double last;
        private double firstNx;
        private double firstNy;
        private double firstNz;
        private double leastOverlap;
        private double outNx;
        private double outNy;
        private double outNz;

        void begin(
                OrientedBox box,
                double dx,
                double dy,
                double dz,
                double minX,
                double minY,
                double minZ,
                double maxX,
                double maxY,
                double maxZ) {
            this.box = box;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            hx = (maxX - minX) * 0.5;
            hy = (maxY - minY) * 0.5;
            hz = (maxZ - minZ) * 0.5;
            cx = (minX + maxX) * 0.5 - box.x;
            cy = (minY + maxY) * 0.5 - box.y;
            cz = (minZ + maxZ) * 0.5 - box.z;
            first = Double.NEGATIVE_INFINITY;
            last = Double.POSITIVE_INFINITY;
            firstNx = 0.0;
            firstNy = 0.0;
            firstNz = 0.0;
            leastOverlap = Double.POSITIVE_INFINITY;
            outNx = 0.0;
            outNy = 0.0;
            outNz = 0.0;
        }

        boolean testCross(double lx, double ly, double lz) {
            double lengthSq = lx * lx + ly * ly + lz * lz;
            if (lengthSq < EPSILON) {
                return true; // parallel edges: the faces already said everything this could
            }
            double inverse = 1.0 / Math.sqrt(lengthSq);
            return test(lx * inverse, ly * inverse, lz * inverse);
        }

        /**
         * One axis: when the two boxes touch along it. False when they never do within the sweep,
         * which settles the whole question.
         *
         * <p>⚠️⚠️ The touch is <b>exact</b> — the two faces meeting, gap zero — and the skin is only
         * what decides whether boxes already that close count as inside each other. The touch used
         * to be where they overlapped by the skin, so a body came to rest a skin deep in what it
         * landed on and the next move began inside it: pushed out first, it made more than it was
         * asked along its up, which read as meeting something, and the solver dropped the upward
         * velocity of every jump and bounce off a surface the body had landed on. Measured: a body
         * bounced off a slime wall rose half a block and stopped dead.
         */
        boolean test(double lx, double ly, double lz) {
            double[] a = box.axes;
            double reachA = box.e0 * Math.abs(a[0] * lx + a[1] * ly + a[2] * lz)
                    + box.e1 * Math.abs(a[3] * lx + a[4] * ly + a[5] * lz)
                    + box.e2 * Math.abs(a[6] * lx + a[7] * ly + a[8] * lz);
            double reachB = hx * Math.abs(lx) + hy * Math.abs(ly) + hz * Math.abs(lz);
            double reach = reachA + reachB;
            // where the other box is along the axis, and how the moving one travels along it: the
            // gap between centres at time t is s - v·t, and they touch once |s - v·t| is down to reach
            double s = cx * lx + cy * ly + cz * lz;
            double v = dx * lx + dy * ly + dz * lz;
            double overlap = reach - Math.abs(s);
            if (overlap < leastOverlap) {
                leastOverlap = overlap;
                // out is away from the other box; a box dead centre goes back the way it came
                double side = s != 0.0 ? Math.signum(s) : (v != 0.0 ? Math.signum(v) : 1.0);
                outNx = -side * lx;
                outNy = -side * ly;
                outNz = -side * lz;
            }
            if (overlap <= SKIN && (Math.abs(v) < EPSILON || s * v <= 0.0)) {
                // apart, or no closer than touching, and not closing: apart for the whole sweep.
                // Touching is not overlapping, and leaving is never blocked
                return false;
            }
            if (Math.abs(v) < EPSILON) {
                return true; // deeper than touching, and staying so
            }
            double t1 = (s - reach) / v;
            double t2 = (s + reach) / v;
            double enter = Math.min(t1, t2);
            double exit = Math.max(t1, t2);
            if (enter > first) {
                first = enter;
                // at the moment of touching the other box is on the side the gap then points to,
                // and the normal points from it to the moving box
                double side = Math.signum(s - v * enter);
                firstNx = -side * lx;
                firstNy = -side * ly;
                firstNz = -side * lz;
            }
            if (exit < last) {
                last = exit;
            }
            return first <= last && first <= 1.0 && last >= 0.0;
        }

        boolean finish(SweepHit out) {
            if (first > 1.0 || last < 0.0 || first > last) {
                return false;
            }
            out.exactNormal = false;
            if (leastOverlap > SKIN) {
                // inside it before moving at all, deeper than touching: which way out, and how far
                out.startPenetrating = true;
                out.time = 0.0;
                out.nx = outNx;
                out.ny = outNy;
                out.nz = outNz;
                out.depth = leastOverlap;
                return true;
            }
            // touching already and closing is a touch at once
            out.startPenetrating = false;
            out.time = Math.max(first, 0.0);
            out.nx = firstNx;
            out.ny = firstNy;
            out.nz = firstNz;
            out.depth = 0.0;
            return true;
        }
    }
}
