package com.lowdragmc.entitystudio.core.collision;

import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The geometry of one collider, in blocks, in its own local space.
 *
 * <p>Five kinds. A box, a sphere and a capsule are what a body is made of, and the only three a query is made of: an
 * attack window's shape, a trace's, a targeting area's. A convex hull and a mesh are for colliders only, as Unity's
 * MeshCollider and Unreal's convex and complex collision are: a hull wraps the mesh asset it names, or is corners the
 * collider generator made from part of one, never typed in; a mesh is the triangles of the mesh asset it names. A mesh
 * only stands and is met — it never looks for anything itself and never moves with a simulated body ({@link Kind#MESH}).
 *
 * <p>Local space, not world: where the shape ends up is the owning object's transform, which for a collider on a bone
 * is the pose. A baked world position would freeze it at whatever the body was doing when the prefab was saved.
 *
 * <p>The box is an OBB and the capsule has an axis, which is the whole reason the query layer exists: Minecraft can
 * only express an axis-aligned box, so a rotated sword edge or a bent tail is unrepresentable to it (doc 28 §2.2).
 */
public final class EsShape implements IConfigurable {

    public enum Kind {
        /** Half-extents on each axis; rotated by the owner's transform. */
        BOX,
        /** A radius about the owner's origin. */
        SPHERE,
        /** A radius swept along the owner's local Y, {@code halfHeight} either way from the origin. */
        CAPSULE,
        /**
         * A convex hull of at most {@link #MAX_CONVEX_POINTS} corners: around the whole of the mesh {@link #mesh} names,
         * as Unity's MeshCollider with Convex ticked; or, naming none, around {@link #convexPoints}, which the collider
         * generator made from part of one. Never typed in.
         */
        CONVEX,
        /**
         * The triangles of {@link #mesh}. Stands and is met: what walks into it is stopped, what is thrown at it
         * bounces off and a trace finds it; but it looks for nothing itself (no overlap events, never an attack's
         * shape) and is never part of a simulated body — Unity's concave MeshCollider, which can neither be a trigger
         * nor ride a non-kinematic Rigidbody; Unreal's complex collision, which does not simulate.
         */
        MESH
    }

    /** The kinds a query may be made of — every shape that is not a collider's. */
    public static final List<Kind> QUERY_KINDS = List.of(Kind.BOX, Kind.SPHERE, Kind.CAPSULE);

    private static final List<Kind> COLLIDER_KINDS = List.of(Kind.values());

    /** The most corners a hull keeps: Box3D's largest hull. */
    public static final int MAX_CONVEX_POINTS = 128;

    private static final float[] NO_POINTS = new float[0];
    private static final int[] NO_TRIANGLES = new int[0];

    @Configurable(name = "es.collider.kind", tips = "es.collider.kind.tips")
    public Kind kind = Kind.BOX;

    /**
     * The bounds these numbers are edited within, named because the rows are not the only writer. A scale gizmo
     * ({@code AttackNotify}'s placement) drags them too without going through the row that declares the range;
     * dragged to the volume's centre it wrote a radius of 0 — a swept point, a bounding radius of 0, and a row showing
     * a number outside its range. So the clamp lives here, and {@link #clampRadius} / {@link #clampHalfHeight} are what
     * the other writers use.
     */
    public static final double MIN_RADIUS = 0.01;
    /** No dimension goes past this, in blocks — sixteen being a chunk's width. */
    public static final double MAX_SIZE = 16;

    /** Half-extents for {@link Kind#BOX}, in blocks. Ignored by the other two. */
    @Configurable(name = "es.collider.half_extents", tips = "es.collider.half_extents.tips")
    @ConfigNumber(
            range = {MIN_RADIUS, MAX_SIZE},
            wheel = 0.05)
    public Vector3f halfExtents = new Vector3f(0.25f, 0.25f, 0.25f);

    /** Radius for {@link Kind#SPHERE} and {@link Kind#CAPSULE}, in blocks. */
    @Configurable(name = "es.collider.radius", tips = "es.collider.radius.tips")
    @ConfigNumber(
            range = {MIN_RADIUS, MAX_SIZE},
            wheel = 0.05)
    public float radius = 0.25f;

    /** Half the straight section of a {@link Kind#CAPSULE}, in blocks. The caps are on top of it. */
    @Configurable(name = "es.collider.half_height", tips = "es.collider.half_height.tips")
    @ConfigNumber(
            range = {0, MAX_SIZE},
            wheel = 0.05)
    public float halfHeight = 0.5f;

    /**
     * {@link Kind#CONVEX}'s corners when it names no mesh, x, y, z each, in blocks. Not to be written: a new hull is a
     * new array. Read through {@link #hullPoints()}, which is the mesh's hull when it names one.
     */
    @Persisted
    public float[] convexPoints = NO_POINTS;

    /**
     * {@link Kind#CONVEX}'s faces, three indices into {@link #convexPoints} each, counter-clockwise seen from outside —
     * what it is drawn with. Not to be written. Read through {@link #hullTriangles()}.
     */
    @Persisted
    public int[] convexTriangles = NO_TRIANGLES;

    /** {@link Kind#MESH}'s triangles, and the model {@link Kind#CONVEX} wraps when it names one. */
    @Configurable(name = "es.collider.mesh", tips = "es.collider.mesh.tips")
    @ESAssetRef(ESAssetKinds.MESH_ID)
    public AssetRef mesh = AssetRef.EMPTY;

    /**
     * {@link Kind#CONVEX} naming a {@link #mesh}: the hull of the mesh's corners, put here by whatever places the shape
     * (a collider, from {@link #mesh}), as {@link #collisionMesh} is for a mesh; null until then. While it is here it
     * is the hull, whatever {@link #convexPoints} holds.
     */
    @Nullable
    public QuickHull.Hull meshHull;

    /**
     * {@link Kind#MESH}: whether its triangles stop what comes at them from behind too. A mesh's triangles only stop
     * what comes at their front, which is right for a closed model and lets one walk through a lone plane from its
     * back. Off by default, as Unreal's {@code bDoubleSidedGeometry}; the collider generator turns it on for a mesh
     * that is not closed.
     */
    @Configurable(name = "es.collider.two_sided", tips = "es.collider.two_sided.tips")
    public boolean meshTwoSided;

    /**
     * {@link Kind#MESH}'s triangles on this side, put here by whatever places the shape (a collider, from
     * {@link #mesh}); null until then, and a mesh without them is nowhere.
     */
    @Nullable
    public CollisionMesh collisionMesh;

    /** {@link Kind#MESH}'s stretch along each of its axes: the scale it was {@linkplain #scaled scaled} by. */
    public final Vector3f meshScale = new Vector3f(1f);

    /** Whether the Inspector offers the collider-only kinds — see {@link #forColliders()}. */
    private boolean colliderKinds;

    /**
     * A number that is the only thing giving the volume size along an axis — a radius, or one of a box's half extents
     * — held inside the range its row declares. Never zero: that is a volume nothing can overlap.
     */
    public static float clampRadius(float value) {
        return (float) Math.min(MAX_SIZE, Math.max(MIN_RADIUS, value));
    }

    /**
     * A {@link Kind#CAPSULE}'s half height, which may be zero — a capsule with no straight section is a sphere, its
     * radius still giving it size. Only the sign is refused.
     */
    public static float clampHalfHeight(float value) {
        return (float) Math.min(MAX_SIZE, Math.max(0, value));
    }

    public EsShape() {}

    /** A collider's shape: one its Inspector also offers {@link Kind#CONVEX} and {@link Kind#MESH} for. */
    public static EsShape forColliders() {
        EsShape shape = new EsShape();
        shape.colliderKinds = true;
        return shape;
    }

    /** Whether this kind of shape can be what a query is made of — not a {@link Kind#MESH}. */
    public boolean canQuery() {
        return kind != Kind.MESH;
    }

    /** Whether it is a {@link Kind#CONVEX} wrapping the mesh it names, rather than corners of its own. */
    public boolean hullOfMesh() {
        return kind == Kind.CONVEX && !mesh.isEmpty();
    }

    /**
     * {@link Kind#CONVEX}'s corners: {@link #convexPoints}, or for one naming a mesh the mesh's hull ({@link #meshHull})
     * — none until the mesh is found, and none for a flat one, never the corners it had before it named the mesh. Not
     * to be written.
     */
    public float[] hullPoints() {
        if (!hullOfMesh()) {
            return convexPoints;
        }
        return meshHull != null ? meshHull.vertices() : NO_POINTS;
    }

    /** The faces over {@link #hullPoints()}. Not to be written. */
    public int[] hullTriangles() {
        if (!hullOfMesh()) {
            return convexTriangles;
        }
        return meshHull != null ? meshHull.triangles() : NO_TRIANGLES;
    }

    // ---- the inspector ----

    /**
     * Only the numbers this kind of shape has. Built by hand, not from the annotations: the annotation walk draws
     * every {@code @Configurable} field, so a sphere offered Half Extents and Half Height — two rows that do nothing,
     * indistinguishable from the one that does (an author reported exactly that confusion). A field that cannot affect
     * the thing being edited must not be on screen.
     *
     * <p>The fields keep their annotations: they still persist the shape, and a row's name and tooltip are read off
     * them ({@link #row}). Only which of them appear is decided here, by the kind.
     *
     * <p>One place, every editor: LDLib2 hands a {@code subConfigurable} field's own {@code buildConfigurator} the
     * group instead of walking its fields ({@code ConfiguratorParser}), so the collider component, an attack window's
     * inline volume and whatever holds a shape next all get this without a line of their own.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // The labels are LDLib2's own (EnumAccessor.getEnumDisplayKey), as every other enum row in this project; a
        // private prettifier would make this one dropdown look unlike the rest of the Inspector.
        Configurator kinds = new ConfiguratorSelectorConfigurator<>(
                "es.collider.kind",
                () -> kind,
                chosen -> kind = chosen == null ? Kind.BOX : chosen,
                Kind.BOX,
                true,
                colliderKinds ? COLLIDER_KINDS : QUERY_KINDS,
                EnumAccessor::getEnumDisplayKey,
                this::kindRows);
        kinds.setTips("es.collider.kind.tips");
        father.addConfigurator(kinds);
    }

    /** The rows one kind of shape is made of — see {@link #buildConfigurator}. */
    private void kindRows(Kind chosen, ConfiguratorGroup rows) {
        switch (chosen) {
            case BOX -> row(rows, "halfExtents");
            case SPHERE -> row(rows, "radius");
            case CAPSULE -> {
                row(rows, "radius");
                row(rows, "halfHeight");
            }
            case CONVEX -> {
                // the mesh it wraps, said in a hull's words: a mesh collider's tooltip is about loose triangles
                row(rows, "mesh", "es.collider.hull_mesh", "es.collider.hull_mesh.tips");
                rows.addConfigurator(new CornerCount());
            }
            case MESH -> {
                row(rows, "mesh");
                row(rows, "meshTwoSided");
            }
        }
    }

    /**
     * How many corners the hull has, read again every screen tick: picking a mesh changes it without the rows being
     * built again, and a mesh's hull is only known once whatever places the shape has looked the mesh up.
     */
    private final class CornerCount extends Configurator {
        private final Label count = new Label();
        private int shown = -1;

        private CornerCount() {
            super("es.collider.convex_points");
            setTips("es.collider.convex_points.tips");
            // as tall as the row's name and centred the same way, or the number sits above it
            count.textStyle(style -> style.textAlignVertical(Vertical.CENTER)).layout(layout -> layout.height(14));
            addInlineChild(count);
            screenTick();
        }

        @Override
        public void screenTick() {
            super.screenTick();
            int now = hullPoints().length / 3;
            if (now != shown) {
                shown = now;
                count.setText(Component.literal(Integer.toString(now)));
            }
        }
    }

    /**
     * One field's own row, as the annotation walk would have drawn it — same accessor, {@code @ConfigNumber} range,
     * name and tooltip. Reflection because the alternative is writing the accessor's choice out again per field and
     * having the two drift.
     */
    private void row(ConfiguratorGroup rows, String fieldName) {
        Configurable configurable = field(fieldName).getAnnotation(Configurable.class);
        row(rows, fieldName, configurable.name(), configurable.tips());
    }

    /** {@link #row(ConfiguratorGroup, String)} under another name and tooltip. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void row(ConfiguratorGroup rows, String fieldName, String name, String... tips) {
        Field field = field(fieldName);
        Configurable configurable = field.getAnnotation(Configurable.class);
        IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(field.getGenericType());
        Configurator row = accessor.create(
                name, () -> read(field), value -> write(field, value), configurable.forceUpdate(), field, this);
        row.setTips(tips);
        rows.addConfigurator(row);
    }

    private static Field field(String fieldName) {
        Field field;
        try {
            field = EsShape.class.getDeclaredField(fieldName);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("no shape field called '" + fieldName + "'", e);
        }
        field.setAccessible(true);
        return field;
    }

    private Object read(Field field) {
        try {
            return field.get(this);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }

    private void write(Field field, Object value) {
        try {
            field.set(this, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }

    public static EsShape box(float x, float y, float z) {
        EsShape shape = new EsShape();
        shape.kind = Kind.BOX;
        shape.halfExtents.set(x, y, z);
        return shape;
    }

    public static EsShape sphere(float radius) {
        EsShape shape = new EsShape();
        shape.kind = Kind.SPHERE;
        shape.radius = radius;
        return shape;
    }

    public static EsShape capsule(float radius, float halfHeight) {
        EsShape shape = new EsShape();
        shape.kind = Kind.CAPSULE;
        shape.radius = radius;
        shape.halfHeight = halfHeight;
        return shape;
    }

    /**
     * A hull: {@code points} its corners ({@code [x, y, z]} each, at most {@link #MAX_CONVEX_POINTS}), {@code triangles}
     * its faces over them, counter-clockwise from outside. Both kept, not copied.
     */
    public static EsShape convex(float[] points, int[] triangles) {
        EsShape shape = forColliders();
        shape.kind = Kind.CONVEX;
        shape.convexPoints = points;
        shape.convexTriangles = triangles;
        return shape;
    }

    /** The triangles of the mesh {@code mesh} names. */
    public static EsShape mesh(AssetRef mesh) {
        EsShape shape = forColliders();
        shape.kind = Kind.MESH;
        shape.mesh = mesh;
        return shape;
    }

    /**
     * The radius of a sphere at the origin that contains the whole shape: what a broad phase needs when it has a
     * transform but has not looked at the geometry, and what makes a body's query bounds computable without asking the
     * backend. A mesh whose triangles are not here yet is a point.
     */
    public float boundingRadius() {
        return switch (kind) {
            case BOX -> halfExtents.length();
            case SPHERE -> radius;
            case CAPSULE -> halfHeight + radius;
            case CONVEX -> {
                float[] points = hullPoints();
                float most = 0f;
                for (int i = 0; i + 2 < points.length; i += 3) {
                    float x = points[i], y = points[i + 1], z = points[i + 2];
                    most = Math.max(most, x * x + y * y + z * z);
                }
                yield (float) Math.sqrt(most);
            }
            case MESH ->
                collisionMesh == null
                        ? 0f
                        : collisionMesh.boundingRadius() * Math.max(meshScale.x, Math.max(meshScale.y, meshScale.z));
        };
    }

    public EsShape copy() {
        return scaled(1f, new EsShape());
    }

    /**
     * Whether {@code other} is the same shape — the kind and the numbers that kind reads; for a mesh, the same
     * triangles too, so a mesh imported again is another shape.
     */
    public boolean sameAs(@Nullable EsShape other) {
        if (other == null || other.kind != kind) {
            return false;
        }
        return switch (kind) {
            case BOX -> halfExtents.equals(other.halfExtents);
            case SPHERE -> radius == other.radius;
            case CAPSULE -> radius == other.radius && halfHeight == other.halfHeight;
            case CONVEX -> mesh.equals(other.mesh) && Arrays.equals(hullPoints(), other.hullPoints());
            case MESH ->
                mesh.equals(other.mesh)
                        && meshTwoSided == other.meshTwoSided
                        && collisionMesh == other.collisionMesh
                        && meshScale.equals(other.meshScale);
        };
    }

    /**
     * This shape at {@code scale} times its size, written into {@code dest}: what a volume on a scaled object is built
     * at, and what an attack window hands the query for a source it sampled this tick. Into a caller's object so a
     * window sampling its sources every tick allocates nothing.
     */
    public EsShape scaled(float scale, EsShape dest) {
        dest.kind = kind;
        // Sizes, so never negative nor not-a-number: a script or a file can hand either in, and a negative
        // half extent turned the separating-axis test inside out while the backend's corner set still hit
        float by = Math.abs(scale);
        dest.halfExtents.set(size(halfExtents.x * by), size(halfExtents.y * by), size(halfExtents.z * by));
        dest.radius = size(radius * by);
        dest.halfHeight = size(halfHeight * by);
        float stretch = Float.isFinite(by) ? by : 0f;
        scaleBody(stretch, stretch, stretch, dest);
        return dest;
    }

    /**
     * A hull's corners and a mesh's stretch, scaled per axis into {@code dest}: a hull stretched is the hull of its
     * stretched corners, and a mesh keeps its triangles and is told how far it is stretched. A mesh's hull goes along
     * stretched, so the copy is still the hull of the mesh it names.
     */
    private void scaleBody(float sx, float sy, float sz, EsShape dest) {
        dest.convexPoints = stretched(convexPoints, sx, sy, sz);
        dest.convexTriangles = convexTriangles;
        if (meshHull == null || !hullOfMesh()) {
            dest.meshHull = null;
        } else {
            float[] corners = stretched(meshHull.vertices(), sx, sy, sz);
            dest.meshHull =
                    corners == meshHull.vertices() ? meshHull : new QuickHull.Hull(corners, meshHull.triangles());
        }
        dest.mesh = mesh;
        dest.meshTwoSided = meshTwoSided;
        dest.collisionMesh = collisionMesh;
        dest.meshScale.set(meshScale.x * sx, meshScale.y * sy, meshScale.z * sz);
    }

    /** {@code corners} scaled per axis: the same array at full size, else a new one, never written over. */
    private static float[] stretched(float[] corners, float sx, float sy, float sz) {
        if ((sx == 1f && sy == 1f && sz == 1f) || corners.length == 0) {
            return corners;
        }
        // a new array: the one dest holds may be another shape's, handed over by a copy at full size
        float[] points = new float[corners.length];
        for (int i = 0; i + 2 < corners.length; i += 3) {
            points[i] = corners[i] * sx;
            points[i + 1] = corners[i + 1] * sy;
            points[i + 2] = corners[i + 2] * sz;
        }
        return points;
    }

    /**
     * This shape under a scale that differs per axis (its own axes), written into {@code dest}. Unreal's shape
     * components, rule for rule, because a primitive cannot be stretched into anything but another primitive of its
     * kind:
     *
     * <ul>
     *   <li>a box takes each axis's scale on that axis's half extent ({@code UBoxComponent::GetScaledBoxExtent});</li>
     *   <li>a sphere takes the smallest ({@code USphereComponent::GetShapeScale}), so it stays inside the ellipsoid the
     *       scale describes;</li>
     *   <li>a capsule's radius takes the smaller of the two axes across it and its whole length the one along it
     *       ({@code UCapsuleComponent::GetScaledCapsuleRadius} / {@code GetScaledCapsuleHalfHeight}). Unreal's capsule
     *       runs along Z and its half height includes the cap; ours runs along Y and {@link #halfHeight} is the
     *       straight part, so the length scaled is {@code halfHeight + radius} and the straight part is what is left
     *       after the new radius.</li>
     * </ul>
     *
     * <p>A uniform scale gives exactly what {@link #scaled(float, EsShape)} does.
     */
    public EsShape scaled(Vector3fc scale, EsShape dest) {
        float sx = Math.abs(scale.x()), sy = Math.abs(scale.y()), sz = Math.abs(scale.z());
        float across = Math.min(sx, sz);
        float length = (halfHeight + radius) * sy;
        dest.kind = kind;
        dest.halfExtents.set(size(halfExtents.x * sx), size(halfExtents.y * sy), size(halfExtents.z * sz));
        float r = kind == Kind.CAPSULE ? size(radius * across) : size(radius * Math.min(sy, across));
        dest.radius = r;
        dest.halfHeight = size(Math.max(0f, length - r));
        scaleBody(size(sx), size(sy), size(sz), dest);
        return dest;
    }

    /** Whether every number of this shape is a size: finite and not negative — what {@link #scaled} makes of it. */
    public boolean isSized() {
        return sized(radius)
                && sized(halfHeight)
                && sized(halfExtents.x)
                && sized(halfExtents.y)
                && sized(halfExtents.z);
    }

    private static boolean sized(float value) {
        return value >= 0f && value < Float.POSITIVE_INFINITY;
    }

    private static float size(float value) {
        return Float.isFinite(value) ? Math.abs(value) : 0f;
    }

    @Override
    public String toString() {
        return switch (kind) {
            case BOX -> "Box" + halfExtents;
            case SPHERE -> "Sphere(" + radius + ")";
            case CAPSULE -> "Capsule(" + radius + ", " + halfHeight + ")";
            case CONVEX -> "Convex(" + hullPoints().length / 3 + " points" + (hullOfMesh() ? ", " + mesh : "") + ")";
            case MESH -> "Mesh(" + mesh + ")";
        };
    }
}
