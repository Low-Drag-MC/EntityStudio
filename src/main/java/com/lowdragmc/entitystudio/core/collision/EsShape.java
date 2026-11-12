package com.lowdragmc.entitystudio.core.collision;

import com.lowdragmc.lowdraglib2.configurator.ConfiguratorAccessors;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.accessors.IConfiguratorAccessor;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import java.lang.reflect.Field;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The geometry of one collider, in blocks, in its own local space.
 *
 * <p>Three kinds and no more: a box, a sphere and a capsule are what a body is made of, and they are
 * exactly the three the backend has closed-form tests for. A convex hull is the obvious fourth and
 * is deliberately absent until something needs it — an author who reaches for one is usually
 * describing several capsules.
 *
 * <p><b>Local space, not world.</b> Where the shape ends up is the owning object's transform, which
 * for a collider on a bone is the pose. Baking a world position in here would freeze it at whatever
 * the body was doing when the prefab was saved.
 *
 * <p>⚠️ <b>The box is an OBB and the capsule has an axis</b>, which is the whole reason the query
 * layer exists: Minecraft can only express an axis-aligned box, so a rotated sword edge or a bent
 * tail is unrepresentable to it. Nothing here is limited that way (doc 28 §2.2).
 */
public final class EsShape implements IConfigurable {

    public enum Kind {
        /** Half-extents on each axis; rotated by the owner's transform. */
        BOX,
        /** A radius about the owner's origin. */
        SPHERE,
        /** A radius swept along the owner's local Y, {@code halfHeight} either way from the origin. */
        CAPSULE
    }

    @Configurable(name = "es.collider.kind", tips = "es.collider.kind.tips")
    public Kind kind = Kind.BOX;

    /**
     * <b>The bounds every one of these numbers is edited within</b> — named rather than repeated,
     * because the rows are not the only writer.
     *
     * <p>⚠️ A scale gizmo drags these values too ({@code AttackNotify}'s placement), and a gizmo does
     * not go through the row that declares the range. Dragged to the volume's own centre it wrote a
     * radius of 0: a swept "shape" that is a point, a bounding radius of 0, and an Inspector row
     * displaying a number outside the range it is drawn from. So the clamp lives here, next to the
     * declaration, and {@link #clampRadius} / {@link #clampHalfHeight} are what the other writers use.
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
     * A number that is the <b>only</b> thing giving the volume size along an axis — a radius, or one of
     * a box's half extents — held inside the range its row declares. Never zero: that is a volume
     * nothing can overlap.
     */
    public static float clampRadius(float value) {
        return (float) Math.min(MAX_SIZE, Math.max(MIN_RADIUS, value));
    }

    /**
     * A {@link Kind#CAPSULE}'s half height, which <b>may</b> be zero — a capsule with no straight
     * section is a sphere, and its radius is still keeping it alive. Only the sign is refused.
     */
    public static float clampHalfHeight(float value) {
        return (float) Math.min(MAX_SIZE, Math.max(0, value));
    }

    public EsShape() {}

    // ---- the inspector ----

    /**
     * <b>Only the numbers this kind of shape has.</b>
     *
     * <p>⚠️⚠️ Built by hand rather than from the annotations, and the report that caused it is the
     * whole justification: <i>"用 sphere,有 half extents 和 half height,调了感觉不知道会发生什么?只有
     * 调 radius 才会真的感受到 collider 的形状有变化"</i>. The annotation walk draws every
     * {@code @Configurable} field of this object, so a sphere offered Half Extents and Half Height —
     * two rows that do nothing, with no way to tell them from the one that does. A field that cannot
     * affect the thing being edited must not be on screen.
     *
     * <p>The fields keep their annotations: they are still what persists this shape, and the name and
     * tooltip a row is drawn with are still read off them ({@link #row}). What changed is who decides
     * <i>which</i> of them appear — which is the kind, and nothing else.
     *
     * <p>⚠️ One place, every editor. LDLib2 hands a {@code subConfigurable} field's own
     * {@code buildConfigurator} the group instead of walking its fields
     * ({@code ConfiguratorParser}), so the collider component, an attack window's inline volume and
     * whatever holds a shape next all get this without a line of their own.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // ⚠️ The label mapping is LDLib2's own (EnumAccessor.getEnumName), which is what every other
        // enum row in this project reads as. A private prettifier here would make this one dropdown
        // look unlike the rest of the Inspector.
        Configurator kinds = new ConfiguratorSelectorConfigurator<>(
                "es.collider.kind",
                () -> kind,
                chosen -> kind = chosen == null ? Kind.BOX : chosen,
                Kind.BOX,
                true,
                List.of(Kind.values()),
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
        }
    }

    /**
     * One field's own row, exactly as the annotation walk would have drawn it — same accessor, same
     * {@code @ConfigNumber} range, same name and tooltip. Reflection because the alternative is
     * writing the accessor's choice out again per field and having the two drift.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void row(ConfiguratorGroup rows, String fieldName) {
        Field field;
        try {
            field = EsShape.class.getDeclaredField(fieldName);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("no shape field called '" + fieldName + "'", e);
        }
        field.setAccessible(true);
        Configurable configurable = field.getAnnotation(Configurable.class);
        IConfiguratorAccessor accessor = ConfiguratorAccessors.findByType(field.getGenericType());
        Configurator row = accessor.create(
                configurable.name(),
                () -> read(field),
                value -> write(field, value),
                configurable.forceUpdate(),
                field,
                this);
        row.setTips(configurable.tips());
        rows.addConfigurator(row);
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
     * The radius of a sphere at the origin that contains the whole shape.
     *
     * <p>What a broad phase needs when it has a transform but has not looked at the geometry — and
     * what makes a body's query bounds computable without asking the backend anything.
     */
    public float boundingRadius() {
        return switch (kind) {
            case BOX -> halfExtents.length();
            case SPHERE -> radius;
            case CAPSULE -> halfHeight + radius;
        };
    }

    public EsShape copy() {
        return scaled(1f, new EsShape());
    }

    /** Whether {@code other} is the same shape — the kind and the numbers that kind reads. */
    public boolean sameAs(@Nullable EsShape other) {
        if (other == null || other.kind != kind) {
            return false;
        }
        return switch (kind) {
            case BOX -> halfExtents.equals(other.halfExtents);
            case SPHERE -> radius == other.radius;
            case CAPSULE -> radius == other.radius && halfHeight == other.halfHeight;
        };
    }

    /**
     * This shape at {@code scale} times its size, written into {@code dest} — the same kind, every
     * dimension multiplied. What a volume on a scaled object is built at, and what an attack window
     * hands the query for a source it sampled this tick; into a caller's object so that a window
     * sampling its sources every tick allocates nothing.
     */
    public EsShape scaled(float scale, EsShape dest) {
        dest.kind = kind;
        // ⚠️ Sizes, so never negative nor not-a-number: a script or a file can hand either in, and a negative
        // half extent turned the separating-axis test inside out while the backend's corner set still hit
        float by = Math.abs(scale);
        dest.halfExtents.set(size(halfExtents.x * by), size(halfExtents.y * by), size(halfExtents.z * by));
        dest.radius = size(radius * by);
        dest.halfHeight = size(halfHeight * by);
        return dest;
    }

    /**
     * <b>This shape under a scale that differs per axis</b> — its own axes' — written into {@code dest}.
     * Unreal's shape components, rule for rule, because a primitive cannot be stretched into anything but
     * another primitive of its kind:
     *
     * <ul>
     *   <li>a box takes each axis's scale on that axis's half extent
     *       ({@code UBoxComponent::GetScaledBoxExtent}, {@code BoxComponent.h:75});</li>
     *   <li>a sphere takes the smallest ({@code USphereComponent::GetShapeScale},
     *       {@code SphereComponent.h:81}) — it stays inside the ellipsoid the scale describes;</li>
     *   <li>a capsule's radius takes the smaller of the two axes across it and its whole length the one
     *       along it ({@code UCapsuleComponent}, {@code CapsuleComponent.h:202-210}). Unreal's capsule
     *       runs along Z and its half height includes the cap; ours runs along Y and {@link #halfHeight}
     *       is the straight part, so the length scaled is {@code halfHeight + radius} and the straight
     *       part what is left of it after the new radius.</li>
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
        };
    }
}
