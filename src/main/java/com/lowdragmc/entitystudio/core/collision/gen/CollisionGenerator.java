package com.lowdragmc.entitystudio.core.collision.gen;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * The colliders for one model: what the collider generator tool runs for each mesh it is pointed at, off the render
 * thread. Pure — triangles in, shapes out, in the model's own space.
 *
 * <p>Automatic, for something that stands still, takes the cheapest shape that is close enough, in the order Box3D
 * pays for them — sphere, capsule, box, hull; and otherwise the triangles themselves, which a body that never moves
 * can afford (both Unity and Unreal default static scenery to its mesh). Not a shape for each loose piece: every
 * collider costs its tick whatever its shape, and an imported level whose props came out as five boxes each paid
 * five times over for what one mesh holds exactly.
 * For something that moves it is the cheapest close shape again, and otherwise a few hulls cut out of it
 * ({@link Decomposer}), since a moving body cannot carry a mesh. "Close enough" is {@link #tolerance}.
 */
public final class CollisionGenerator {

    /** What to make. */
    public enum Mode {
        /** The cheapest that is close enough. */
        AUTO,
        BOX,
        SPHERE,
        CAPSULE,
        /** One hull; cut into several for a moving body when one is not close enough. */
        HULL,
        /** The triangles themselves; never on a moving body, which gets hulls instead. */
        MESH
    }

    /**
     * @param precision 0 to 1: how close a shape has to be — half way is the usual tolerance, each end two times
     *     looser or tighter
     * @param moving whether the shapes will be a simulated body's, which cannot be a mesh
     * @param hulls the most hulls a moving body is cut into
     * @param scale how many blocks a unit of the model is, so the tolerance, which is in blocks, means the same
     *     whatever the model's size in its file
     */
    public record Options(Mode mode, double precision, boolean moving, int hulls, double scale) {}

    /**
     * What a model comes out as: shapes, or its own triangles ({@link #mesh}), both sides of them for a model with
     * no closed outward-facing surface. {@code error} is how far off it is, in the model's units, beside the
     * tolerance it was held to.
     */
    public record Result(List<Fit> fits, boolean mesh, boolean twoSided, double error, double tolerance) {

        static Result of(List<Fit> fits, double error, double tolerance) {
            return new Result(List.copyOf(fits), false, false, error, tolerance);
        }

        static Result mesh(TriangleSoup model, double tolerance) {
            return new Result(List.of(), true, !model.isSolid(), 0, tolerance);
        }
    }

    /** The most corners a generated hull has: Box3D's hull limit is 128 faces, which a round hull meets near 44. */
    public static final int HULL_CORNERS = 32;
    /** The thinnest a box is made, in blocks either side, so a flat floor does not become a sheet things fall through. */
    public static final double MIN_HALF_THICKNESS = 0.05;

    private CollisionGenerator() {}

    /**
     * How far a shape may be from the model, in blocks, for a model {@code diagonal} blocks across: three hundredths
     * of its size, at least two hundredths of a block and at most a tenth — then halved or doubled by
     * {@code precision}.
     */
    public static double tolerance(double diagonal, double precision) {
        double usual = Math.min(0.1, Math.max(0.02, 0.03 * diagonal));
        return usual * Math.pow(4, 0.5 - Math.max(0, Math.min(1, precision)));
    }

    /** The shapes for one model; an empty model comes back with none. */
    public static Result generate(TriangleSoup model, Options options, BooleanSupplier cancelled) {
        double scale = options.scale() > 0 ? options.scale() : 1;
        double tolerance = tolerance(model.diagonal() * scale, options.precision()) / scale;
        if (model.isEmpty()) {
            return Result.of(List.of(), 0, tolerance);
        }
        Measure measure = new Measure(model, tolerance);
        Mode mode = options.mode();
        if (mode == Mode.MESH && !options.moving()) {
            return Result.mesh(model, tolerance);
        }
        Shapes whole = new Shapes(model);
        // never thinner than a shape's smallest size, or the box would be grown past where thicken put it
        double thin = Math.max(MIN_HALF_THICKNESS / scale, EsShape.MIN_RADIUS);
        switch (mode) {
            case SPHERE -> {
                return one(orHull(whole.sphere(), whole, thin), whole, measure, tolerance);
            }
            case CAPSULE -> {
                return one(orHull(whole.capsule(), whole, thin), whole, measure, tolerance);
            }
            case BOX -> {
                return one(orHull(thicken(whole.box(), model, thin), whole, thin), whole, measure, tolerance);
            }
            case HULL -> {
                Fit hull = whole.hull();
                if (hull == null) {
                    return one(thicken(whole.box(), model, thin), whole, measure, tolerance);
                }
                if (!options.moving()) {
                    return one(hull, whole, measure, tolerance);
                }
            }
            default -> {
                Fit cheapest = cheapest(whole, measure, tolerance, thin);
                if (cheapest != null) {
                    return one(cheapest, whole, measure, tolerance);
                }
                if (!options.moving()) {
                    return Result.mesh(model, tolerance);
                }
            }
        }
        // a moving body, and one hull is not close enough
        int budget = Math.max(1, options.hulls());
        List<Fit> parts = Decomposer.run(model, measure, tolerance, budget, HULL_CORNERS, cancelled);
        List<Fit> fits = new ArrayList<>(parts.size());
        double error = 0;
        for (Fit part : parts) {
            Fit fit = part instanceof Fit.Box box ? thicken(box, model, thin) : part;
            fits.add(fit instanceof Fit.Box box && !fits(box) ? boxHull(box) : fit);
        }
        for (Fit fit : fits) {
            error = Math.max(error, coverError(fit, measure));
        }
        return Result.of(fits, error, tolerance);
    }

    /**
     * {@code fit} when a collider can be that size; else the model's hull, which has no largest size — a shape asked for
     * by name and too big to be one is better kept as close to the model as a hull is than shrunk to the limit.
     */
    private static Fit orHull(Fit fit, Shapes whole, double thin) {
        if (fits(fit)) {
            return fit;
        }
        Fit hull = whole.hull();
        return hull != null ? hull : boxHull(thicken(whole.box(), whole.model, thin));
    }

    /** A box as the hull of its eight corners: the same solid, with no largest size. */
    static Fit.Hull boxHull(Fit.Box box) {
        float[] corners = new float[8 * 3];
        Vector3d corner = new Vector3d();
        for (int i = 0; i < 8; i++) {
            corner.set(
                    (i & 1) == 0 ? -box.half().x : box.half().x,
                    (i & 2) == 0 ? -box.half().y : box.half().y,
                    (i & 4) == 0 ? -box.half().z : box.half().z);
            box.rotation().transform(corner).add(box.centre());
            corners[i * 3] = (float) corner.x;
            corners[i * 3 + 1] = (float) corner.y;
            corners[i * 3 + 2] = (float) corner.z;
        }
        QuickHull.Hull hull = QuickHull.build(corners, 8, 8);
        if (hull == null) {
            throw new IllegalStateException("a box of " + box.half() + " has no hull");
        }
        return new Fit.Hull(hull.vertices(), hull.triangles());
    }

    private static Result one(Fit fit, Shapes whole, Measure measure, double tolerance) {
        return Result.of(
                List.of(fit), measure.error(fit, whole.cover, whole.coverCount, Double.POSITIVE_INFINITY), tolerance);
    }

    /** The overreach alone, for a part of a cut model: what it is meant to hold is its own part, not all of it. */
    private static double coverError(Fit fit, Measure measure) {
        return measure.error(fit, new float[0], 0, Double.POSITIVE_INFINITY);
    }

    /** The first of sphere, capsule, box and hull close enough to the model and not past a shape's largest size. */
    @Nullable
    private static Fit cheapest(Shapes shapes, Measure measure, double tolerance, double thin) {
        Fit sphere = shapes.sphere();
        if (fits(sphere) && measure.error(sphere, shapes.cover, shapes.coverCount, tolerance) <= tolerance) {
            return sphere;
        }
        Fit capsule = shapes.capsule();
        if (fits(capsule) && measure.error(capsule, shapes.cover, shapes.coverCount, tolerance) <= tolerance) {
            return capsule;
        }
        Fit.Box box = shapes.box();
        if (fits(box) && measure.error(box, shapes.cover, shapes.coverCount, tolerance) <= tolerance) {
            return thicken(box, shapes.model, thin);
        }
        Fit hull = shapes.hull();
        if (hull != null && measure.error(hull, shapes.cover, shapes.coverCount, tolerance) <= tolerance) {
            return hull;
        }
        return null;
    }

    /** A size each of a shape's numbers can take — a hull has none. */
    private static boolean fits(Fit fit) {
        double most = EsShape.MAX_SIZE;
        return switch (fit) {
            case Fit.Sphere sphere -> sphere.radius() <= most;
            case Fit.Capsule capsule -> capsule.radius() <= most && capsule.halfHeight() <= most;
            case Fit.Box box -> box.half().x <= most && box.half().y <= most && box.half().z <= most;
            case Fit.Hull hull -> true;
        };
    }

    /**
     * A box at least {@code thin} either side on every axis. Grown behind the model's faces where they all face one
     * way along that axis (a floor grows downward, its top staying where it is walked on); evenly otherwise.
     */
    static Fit.Box thicken(Fit.Box box, TriangleSoup model, double thin) {
        Vector3d half = new Vector3d(box.half());
        Vector3d centre = new Vector3d(box.centre());
        Quaterniond rotation = box.rotation();
        Vector3d facing = facing(model);
        double area = areaOf(model);
        for (int k = 0; k < 3; k++) {
            double h = half.get(k);
            if (h >= thin) {
                continue;
            }
            Vector3d axis = rotation.transform(new Vector3d(k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0));
            double along = facing.dot(axis);
            if (!model.isSolid() && area > 0 && Math.abs(along) > 0.5 * area) {
                centre.fma(-Math.signum(along) * (thin - h), axis);
            }
            half.setComponent(k, thin);
        }
        return new Fit.Box(centre, rotation, half);
    }

    /** The model's faces' areas, each along its normal, summed. */
    private static Vector3d facing(TriangleSoup model) {
        float[] p = model.positions();
        int[] t = model.triangles();
        Vector3d sum = new Vector3d();
        for (int i = 0; i + 2 < t.length; i += 3) {
            int a = t[i] * 3, b = t[i + 1] * 3, c = t[i + 2] * 3;
            double ux = p[b] - p[a], uy = p[b + 1] - p[a + 1], uz = p[b + 2] - p[a + 2];
            double vx = p[c] - p[a], vy = p[c + 1] - p[a + 1], vz = p[c + 2] - p[a + 2];
            sum.add((uy * vz - uz * vy) * 0.5, (uz * vx - ux * vz) * 0.5, (ux * vy - uy * vx) * 0.5);
        }
        return sum;
    }

    private static double areaOf(TriangleSoup model) {
        float[] p = model.positions();
        int[] t = model.triangles();
        double sum = 0;
        for (int i = 0; i + 2 < t.length; i += 3) {
            sum += TriangleSoup.area2(p, t[i], t[i + 1], t[i + 2]) * 0.5;
        }
        return sum;
    }

    /**
     * The shapes around one model, each made once when first asked for, around all of its corners. Not around its
     * full hull's, which would be fewer: a round model of a few ten thousand corners has every one of them on its
     * hull, and building that hull took seconds where fitting to all the corners takes milliseconds.
     */
    private static final class Shapes {
        /** The corners of the rough hull whose faces a box is tried standing on. */
        private static final int ROUGH_CORNERS = 64;

        final TriangleSoup model;
        final float[] cover;
        final int coverCount;

        private Fit.Sphere sphere;
        private Fit.Capsule capsule;
        private Fit.Box box;
        private Fit hull;
        private boolean hullTried;

        Shapes(TriangleSoup model) {
            this.model = model;
            this.cover = model.positions();
            this.coverCount = model.vertexCount();
        }

        Fit.Sphere sphere() {
            if (sphere == null) {
                sphere = Fitters.sphere(cover, coverCount);
            }
            return sphere;
        }

        Fit.Box box() {
            if (box == null) {
                box = Fitters.box(cover, coverCount, QuickHull.build(cover, coverCount, ROUGH_CORNERS));
            }
            return box;
        }

        Fit.Capsule capsule() {
            if (capsule == null) {
                // along the box's three sides, and up: a column, a log, a tilted pipe
                Fit.Box around = box();
                List<Vector3d> axes = new ArrayList<>(4);
                for (int k = 0; k < 3; k++) {
                    axes.add(around.rotation().transform(new Vector3d(k == 0 ? 1 : 0, k == 1 ? 1 : 0, k == 2 ? 1 : 0)));
                }
                axes.add(new Vector3d(0, 1, 0));
                capsule = Fitters.capsule(cover, coverCount, axes);
            }
            return capsule;
        }

        @Nullable
        Fit hull() {
            if (!hullTried) {
                hullTried = true;
                hull = Fitters.hull(cover, coverCount, HULL_CORNERS);
            }
            return hull;
        }
    }
}
