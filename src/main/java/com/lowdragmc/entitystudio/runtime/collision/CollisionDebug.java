package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A query drawing itself (doc 41 §13.3), both of Unreal's ways:
 * <ul>
 *   <li>asked for on the query — {@link CollisionQuery#debug}: the Kismet trace nodes' {@code DrawDebugType},
 *       {@code TraceColor}, {@code TraceHitColor} and {@code DrawTime}, drawn as {@code KismetTraceUtils.cpp} draws
 *       them — the way in the trace colour up to what blocked it and in the hit colour after, a point at what was
 *       hit;</li>
 *   <li>switched on from outside — a query's {@link CollisionQuery#tag} and the switches here:
 *       {@code FCollisionQueryParams::TraceTag} and the {@code TraceTag} / {@code TraceTagAll} console commands
 *       ({@code /es collision tracetag}), drawn as {@code CollisionDebugDrawing.cpp} draws a scene query — white,
 *       steel blue once anything was met, a red arrow at each block and a green one at each touch, for two
 *       seconds.</li>
 * </ul>
 *
 * <p>Overlaps draw too, which Unreal's overlap nodes do not: {@code SphereOverlapActors} and the rest have no debug
 * pin, and Unreal draws an overlap only through its trace tag ({@code DrawGeomOverlaps}). Ours take the same
 * {@code debug} as a trace, in the same colours — the shape in the trace colour when it found nothing and the hit
 * colour when it did, and a line to each thing found: trace colour for a block, hit colour for a touch.
 *
 * <p>The switches are process-wide: in a game this client hosts they reach both sides; on a dedicated
 * server they reach the server, which has nobody to draw for.
 */
public final class CollisionDebug {

    /** Unreal's scene-query colours (the constants at the top of {@code CollisionDebugDrawing.cpp}). */
    static final int SCENE_TRACE = 0xFFFFFFFF;

    static final int SCENE_HIT = 0xFF9CB3D1;
    static final int SCENE_PENETRATING = 0xFF4040FF;
    static final int SCENE_BLOCK = 0xFFFF4040;
    static final int SCENE_TOUCH = 0xFF40FF40;
    /** Unreal's {@code DebugLineLifetime}. */
    static final float SCENE_LIFETIME = 2f;
    /** Unreal's {@code NormalLength} — 20 cm, in blocks. */
    static final double NORMAL_LENGTH = 0.2;

    private static volatile String traceTag = "";
    private static volatile boolean traceTagAll;

    private CollisionDebug() {}

    /** Unreal's {@code TraceTag <name>}: every query tagged {@code tag} draws itself; empty turns it off. */
    public static void setTraceTag(@Nullable String tag) {
        traceTag = tag == null ? "" : tag.trim();
    }

    public static String traceTag() {
        return traceTag;
    }

    /** Unreal's {@code TraceTagAll}: every query draws itself, tagged or not. */
    public static void setTraceTagAll(boolean all) {
        traceTagAll = all;
    }

    public static boolean traceTagAll() {
        return traceTagAll;
    }

    /** Unreal's {@code UWorld::DebugDrawSceneQueries}: whether a query tagged {@code tag} draws itself. */
    public static boolean drawsTag(@Nullable String tag) {
        String wanted = traceTag;
        return traceTagAll || (!wanted.isEmpty() && wanted.equals(tag));
    }

    // ---- asked for on the query: KismetTraceUtils ----

    /**
     * {@code DrawDebug{Line,Sphere,Box,Capsule}Trace{Single,Multi}}.
     *
     * @param hits  for a single answer, the hit or nothing; for a multi one, the list as answered —
     *              up to and including the first blocker, so the blocker is the last
     */
    static void drawTrace(
            Level level,
            @Nullable EsShape shape,
            Quaternionf rotation,
            Vec3 start,
            Vec3 end,
            List<HitResult> hits,
            boolean multi,
            DrawDebugTrace type,
            float drawTime,
            int traceColor,
            int traceHitColor) {
        boolean persistent = type.persistent();
        float life = type.lifeTime(drawTime);
        HitResult last = hits.isEmpty() ? null : hits.get(hits.size() - 1);
        HitResult blocker = last != null && last.blocking() ? last : null;
        if (shape == null) {
            if (blocker != null) {
                // red up to the blocking hit, green thereafter
                DebugDraw.line(level, start, blocker.impactPoint(), traceColor, persistent, life);
                DebugDraw.line(level, blocker.impactPoint(), end, traceHitColor, persistent, life);
            } else {
                DebugDraw.line(level, start, end, traceColor, persistent, life);
            }
        } else if (shape.kind == EsShape.Kind.CAPSULE) {
            // a capsule at each end and a line between, not a swept hull (DrawDebugCapsuleTraceSingle)
            if (blocker != null) {
                DebugDraw.shape(level, shape, rotation, start, traceColor, persistent, life);
                DebugDraw.shape(level, shape, rotation, blocker.location(), traceColor, persistent, life);
                DebugDraw.line(level, start, blocker.location(), traceColor, persistent, life);
                DebugDraw.shape(level, shape, rotation, end, traceHitColor, persistent, life);
                DebugDraw.line(level, blocker.location(), end, traceHitColor, persistent, life);
            } else {
                DebugDraw.shape(level, shape, rotation, start, traceColor, persistent, life);
                DebugDraw.shape(level, shape, rotation, end, traceColor, persistent, life);
                DebugDraw.line(level, start, end, traceColor, persistent, life);
            }
        } else if (blocker != null) {
            swept(level, shape, rotation, start, blocker.location(), traceColor, persistent, life);
            swept(level, shape, rotation, blocker.location(), end, traceHitColor, persistent, life);
        } else {
            swept(level, shape, rotation, start, end, traceColor, persistent, life);
        }
        if (multi) {
            for (HitResult hit : hits) {
                DebugDraw.point(
                        level,
                        hit.impactPoint(),
                        DebugDraw.IMPACT_POINT_SIZE,
                        hit.blocking() ? traceColor : traceHitColor,
                        persistent,
                        life);
            }
        } else if (blocker != null) {
            DebugDraw.point(level, blocker.impactPoint(), DebugDraw.IMPACT_POINT_SIZE, traceColor, persistent, life);
        }
    }

    /**
     * A sphere or a box, travelling: {@code DrawDebugSweptSphere} is one capsule along the way,
     * {@code DrawDebugSweptBox} the box at both ends with each corner's path between.
     */
    private static void swept(
            Level level,
            EsShape shape,
            Quaternionf rotation,
            Vec3 from,
            Vec3 to,
            int colour,
            boolean persistent,
            float life) {
        Vec3 way = to.subtract(from);
        double length = way.length();
        if (shape.kind == EsShape.Kind.SPHERE) {
            if (length < 1.0E-6) {
                DebugDraw.shape(level, shape, rotation, from, colour, persistent, life);
                return;
            }
            // our capsule's half height is the straight section alone, its caps on top: half the way
            Quaternionf along = new Quaternionf()
                    .rotationTo(
                            0f, 1f, 0f, (float) (way.x / length), (float) (way.y / length), (float) (way.z / length));
            DebugDraw.shape(
                    level,
                    EsShape.capsule(shape.radius, (float) (length / 2)),
                    along,
                    from.add(way.scale(0.5)),
                    colour,
                    persistent,
                    life);
            return;
        }
        DebugDraw.shape(level, shape, rotation, from, colour, persistent, life);
        Vector3f corner = new Vector3f();
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    rotation.transform(
                            corner.set(sx * shape.halfExtents.x, sy * shape.halfExtents.y, sz * shape.halfExtents.z));
                    Vec3 at = from.add(corner.x, corner.y, corner.z);
                    DebugDraw.line(level, at, at.add(way), colour, persistent, life);
                }
            }
        }
        DebugDraw.shape(level, shape, rotation, to, colour, persistent, life);
    }

    /** The overlap counterpart of {@link #drawTrace} — see the class note on why there is one. */
    static void drawOverlap(
            Level level,
            EsShape shape,
            Quaternionf rotation,
            Vec3 at,
            List<OverlapResult> found,
            DrawDebugTrace type,
            float drawTime,
            int traceColor,
            int traceHitColor) {
        boolean persistent = type.persistent();
        float life = type.lifeTime(drawTime);
        DebugDraw.shape(level, shape, rotation, at, found.isEmpty() ? traceColor : traceHitColor, persistent, life);
        for (OverlapResult each : found) {
            DebugDraw.line(
                    level, at, centre(level, each), each.blocking() ? traceColor : traceHitColor, persistent, life);
        }
    }

    // ---- switched on by tag: CollisionDebugDrawing ----

    /** {@code DrawLineTraces} / {@code DrawGeomSweeps}. */
    static void drawTaggedTrace(
            Level level, @Nullable EsShape shape, Quaternionf rotation, Vec3 start, Vec3 end, List<HitResult> hits) {
        int colour = hits.isEmpty() ? SCENE_TRACE : SCENE_HIT;
        if (shape != null
                && shape.kind == EsShape.Kind.CAPSULE
                && !hits.isEmpty()
                && hits.get(0).blocking()) {
            colour = SCENE_PENETRATING; // DrawCapsuleSweeps' own rule, and only its
        }
        DebugDraw.line(level, start, end, colour, false, SCENE_LIFETIME);
        if (shape != null) {
            DebugDraw.shape(level, shape, rotation, start, colour, false, SCENE_LIFETIME);
            DebugDraw.shape(level, shape, rotation, end, colour, false, SCENE_LIFETIME);
            for (Vec3 edge : sweepEdges(shape, rotation)) {
                DebugDraw.line(level, start.add(edge), end.add(edge), colour, false, SCENE_LIFETIME);
            }
        }
        for (HitResult hit : hits) {
            int arrow = hit.blocking() ? SCENE_BLOCK : SCENE_TOUCH;
            Vec3 normal = new Vec3(hit.normal().x, hit.normal().y, hit.normal().z).scale(NORMAL_LENGTH);
            DebugDraw.arrow(
                    level,
                    hit.location(),
                    hit.location().add(normal),
                    DebugDraw.ARROW_SIZE,
                    arrow,
                    false,
                    SCENE_LIFETIME);
            DebugDraw.arrow(
                    level,
                    hit.impactPoint(),
                    hit.impactPoint().add(normal),
                    DebugDraw.ARROW_SIZE,
                    arrow,
                    false,
                    SCENE_LIFETIME);
        }
    }

    /** {@code DrawGeomOverlaps}: the shape, and an arrow to each thing found. */
    static void drawTaggedOverlap(
            Level level, EsShape shape, Quaternionf rotation, Vec3 at, List<OverlapResult> found) {
        DebugDraw.shape(level, shape, rotation, at, found.isEmpty() ? SCENE_TRACE : SCENE_HIT, false, SCENE_LIFETIME);
        for (OverlapResult each : found) {
            DebugDraw.arrow(
                    level,
                    at,
                    centre(level, each),
                    DebugDraw.ARROW_SIZE,
                    each.blocking() ? SCENE_BLOCK : SCENE_TOUCH,
                    false,
                    SCENE_LIFETIME);
        }
    }

    /**
     * Where the lines joining a sweep's two ends run: a sphere's top and bottom, a capsule's two tips,
     * a box's corners — {@code DrawSphereSweeps}, {@code DrawCapsuleSweeps}, {@code DrawBoxSweeps}.
     */
    private static List<Vec3> sweepEdges(EsShape shape, Quaternionf rotation) {
        return switch (shape.kind) {
            case SPHERE -> List.of(new Vec3(0, shape.radius, 0), new Vec3(0, -shape.radius, 0));
            case CAPSULE -> {
                Vector3f tip = rotation.transform(new Vector3f(0f, shape.halfHeight + shape.radius, 0f));
                yield List.of(new Vec3(tip.x, tip.y, tip.z), new Vec3(-tip.x, -tip.y, -tip.z));
            }
            case BOX -> {
                ArrayList<Vec3> corners = new ArrayList<>(8);
                Vector3f corner = new Vector3f();
                for (int sx = -1; sx <= 1; sx += 2) {
                    for (int sy = -1; sy <= 1; sy += 2) {
                        for (int sz = -1; sz <= 1; sz += 2) {
                            rotation.transform(corner.set(
                                    sx * shape.halfExtents.x, sy * shape.halfExtents.y, sz * shape.halfExtents.z));
                            corners.add(new Vec3(corner.x, corner.y, corner.z));
                        }
                    }
                }
                yield corners;
            }
            case CONVEX -> {
                float[] points = shape.hullPoints();
                ArrayList<Vec3> corners = new ArrayList<>(points.length / 3);
                Vector3f corner = new Vector3f();
                for (int i = 0; i + 2 < points.length; i += 3) {
                    rotation.transform(corner.set(points[i], points[i + 1], points[i + 2]));
                    corners.add(new Vec3(corner.x, corner.y, corner.z));
                }
                yield corners;
            }
            // never swept: a mesh is not a query's shape
            case MESH -> List.of();
        };
    }

    /** Where a thing found is: a volume's place, an entity's box's middle, a block's middle. */
    private static Vec3 centre(Level level, OverlapResult found) {
        if (found.volume() != null) {
            return found.volume().worldPositionAbsolute();
        }
        if (found.entity() != null) {
            return found.entity().getBoundingBox().getCenter();
        }
        return found.blockPos() == null ? Vec3.ZERO : Ships.inWorld(level, Vec3.atCenterOf(found.blockPos()));
    }
}
