package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.CachedRigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Reading a pose off an element as a number: how nearly a bone points a given way, from 0 for not at all to 1 for
 * straight at it, to drive a correction by — a shoulder's shape as the arm goes up.
 *
 * @implNote Unreal's {@code RigUnit_SphericalPoseReader}, with its two-step search for the nearest point of an
 *     ellipse. Its four scale factors for each region are pins of their own here, where Unreal has a struct; it
 *     draws its regions, and this draws nothing; and the frame the regions lie in is worked out each time rather
 *     than kept from the first time, so that it follows the rig being given another starting pose.
 */
public final class RigPoseReaderUnits {

    private RigPoseReaderUnits() {}

    private static final float KINDA_SMALL = 1e-4f;
    private static final float INV_PI = (float) (1.0 / Math.PI);

    /** What {@link #sphericalPoseReader} remembers: the elements as last found, and room to work in. */
    public static final class Reader {
        final CachedRigElement driver = new CachedRigElement();
        final CachedRigElement parent = new CachedRigElement();
        final Trs global = new Trs();
        final Trs frame = new Trs();
        final Trs initial = new Trs();
        final Trs parentInitial = new Trs();
        final Quaternionf offset = new Quaternionf();
        final Vector3f normal = new Vector3f();
        /** The nearest point of an ellipse as last asked for: how far off, squared, and whether inside. */
        float distanceSquared;

        boolean inside;
    }

    /**
     * How nearly an element points the way a region on a sphere about it lies: 1 with the element's axis anywhere
     * in the region, falling to 0 across a second region around it, and 0 everywhere else. The sphere is fixed to
     * the element's parent, so it is how the element is turned from its parent that is read. The regions are
     * centred on the z axis of the element's own frame as the rig starts out, turned by an offset to face the pose
     * to be read; each can be squeezed on any of its four sides.
     *
     * @param driverItem            the element read
     * @param driverAxis            the axis of its own that is watched: as a rule the one that points down the bone
     * @param rotationOffset        angles, in degrees about x, y and z, that turn the regions to where they are
     *                              wanted
     * @param activeRegionSize      how big the region that gives 1 is, from 0 to 1: 1 is the whole sphere
     * @param activePositiveWidth   how much of its size the active region has towards the frame's x, from 0 to 1
     * @param activeNegativeWidth   the same away from the frame's x
     * @param activePositiveHeight  the same towards the frame's y
     * @param activeNegativeHeight  the same away from the frame's y
     * @param falloffSize           how big the region is across which it falls to 0; never smaller than the active
     *                              one
     * @param falloffPositiveWidth  how far towards the frame's x the falloff goes beyond the active region: 0 not
     *                              at all, 1 to its full size
     * @param falloffNegativeWidth  the same away from the frame's x
     * @param falloffPositiveHeight the same towards the frame's y
     * @param falloffNegativeHeight the same away from the frame's y
     * @param flipWidthScaling      whether the two sides along x change places: for the mirror image of a rig
     * @param flipHeightScaling     whether the two sides along y change places
     * @param optionalParentItem    the element the sphere is fixed to, in place of the driver's own parent
     */
    @RigUnit(
            id = "hierarchy.spherical_pose_reader",
            name = "Spherical Pose Reader",
            category = "Hierarchy",
            keywords = "corrective,driver,cone,angle,pose",
            pure = true,
            result = "outputParam")
    public static float sphericalPoseReader(
            RigElementKey driverItem,
            @RigUnit.Pin(value = "1, 0, 0") Vector3fc driverAxis,
            @RigUnit.Pin(value = "90, 0, 0") Vector3fc rotationOffset,
            @RigUnit.Pin(value = "0.1") float activeRegionSize,
            @RigUnit.Pin(value = "1") float activePositiveWidth,
            @RigUnit.Pin(value = "1") float activeNegativeWidth,
            @RigUnit.Pin(value = "1") float activePositiveHeight,
            @RigUnit.Pin(value = "1") float activeNegativeHeight,
            @RigUnit.Pin(value = "0.2") float falloffSize,
            @RigUnit.Pin(value = "1") float falloffPositiveWidth,
            @RigUnit.Pin(value = "1") float falloffNegativeWidth,
            @RigUnit.Pin(value = "1") float falloffPositiveHeight,
            @RigUnit.Pin(value = "1") float falloffNegativeHeight,
            boolean flipWidthScaling,
            boolean flipHeightScaling,
            RigElementKey optionalParentItem,
            @RigUnit.State Reader state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigTransformElement driver = state.driver.setKey(driverItem).resolveTransform(h);
        if (driver == null) {
            return 0f;
        }
        // the frame the regions lie in: the driver as the rig starts out, seen from its parent, turned by the
        // offset, and carried by the parent as it is now
        RigTransformElement parent = state.parent.setKey(optionalParentItem).resolveTransform(h);
        if (parent != null) {
            h.getInitialGlobalTransform(parent, state.parentInitial);
            h.getGlobalTransform(parent, state.frame);
        } else {
            h.getParentTransform(driver, true, state.parentInitial);
            h.getParentTransform(driver, false, state.frame);
        }
        h.getInitialGlobalTransform(driver, state.initial);
        state.initial.relativeTo(state.initial, state.parentInitial);
        EulerRotationOrder.XYZ.toQuaternion(rotationOffset, state.offset);
        state.initial.rotation.mul(state.offset);
        state.frame.mul(state.frame, state.initial);

        // which way the driver's axis points now, in that frame
        h.getGlobalTransform(driver, state.global);
        state.global.rotation.transform(driverAxis, state.normal);
        state.frame.rotation.transformInverse(state.normal);
        if (state.normal.lengthSquared() < 1e-12f) {
            return 0f;
        }
        state.normal.normalize();
        float towards = state.normal.z;
        if (Math.abs(towards + 1f) < KINDA_SMALL) {
            // straight away from the regions
            return 0f;
        }
        float magnitude = (float) Math.acos(Math.max(-1f, Math.min(1f, towards))) * INV_PI;
        if (Math.abs(magnitude) < 1e-8f) {
            // straight at the middle of them
            return 1f;
        }
        // flattened onto a disc: the way it leans kept, and how far it leans as the distance from the middle
        float flat = (float) Math.sqrt(state.normal.x * state.normal.x + state.normal.y * state.normal.y);
        float x = flat > 1e-8f ? state.normal.x / flat * magnitude : 0f;
        float y = flat > 1e-8f ? state.normal.y / flat * magnitude : 0f;

        float inner = (float) Math.toRadians(Math.min(Math.max(0.5f, activeRegionSize * 180f), 178f));
        float outer = (float)
                Math.toRadians(Math.min(Math.max((float) Math.toDegrees(inner) + 1f, falloffSize * 180f), 179f));
        // the sides the point is on; flipped, each side takes the other's
        boolean right = (x > 0f) != flipWidthScaling;
        boolean up = (y > 0f) != flipHeightScaling;
        float activeWidth = right ? activePositiveWidth : activeNegativeWidth;
        float activeHeight = up ? activePositiveHeight : activeNegativeHeight;
        float falloffWidth = right ? falloffPositiveWidth : falloffNegativeWidth;
        float falloffHeight = up ? falloffPositiveHeight : falloffNegativeHeight;
        // the falloff reaches from the edge of the active region out to its own full size
        float outerWidth = lerp(inner * activeWidth / outer, 1f, falloffWidth);
        float outerHeight = lerp(inner * activeHeight / outer, 1f, falloffHeight);

        nearest(x, y, activeWidth * inner * INV_PI, activeHeight * inner * INV_PI, state);
        if (state.inside) {
            return 1f;
        }
        float toInner = (float) Math.sqrt(state.distanceSquared);
        nearest(x, y, outerWidth * outer * INV_PI, outerHeight * outer * INV_PI, state);
        if (!state.inside) {
            return 0f;
        }
        float total = toInner + (float) Math.sqrt(state.distanceSquared);
        return total < 1e-4f ? 0f : 1f - toInner / total;
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    /**
     * The point of an ellipse about the origin nearest a point: how far off it is, squared, and whether the point
     * is inside. Two steps of a search that needs no trigonometry, which is near enough for a falloff.
     */
    private static void nearest(float x, float y, float sizeX, float sizeY, Reader out) {
        if (sizeX <= KINDA_SMALL || sizeY <= KINDA_SMALL) {
            out.distanceSquared = x * x + y * y;
            out.inside = out.distanceSquared <= KINDA_SMALL;
            return;
        }
        float px = Math.abs(x);
        float py = Math.abs(y);
        float sizeXSquared = sizeX * sizeX;
        float sizeYSquared = sizeY * sizeY;
        float tx = 0.70710678f;
        float ty = 0.70710678f;
        for (int i = 0; i < 2; i++) {
            float ex = (sizeXSquared - sizeYSquared) * (tx * tx * tx) / sizeX;
            float ey = (sizeYSquared - sizeXSquared) * (ty * ty * ty) / sizeY;
            float rx = sizeX * tx - ex;
            float ry = sizeY * ty - ey;
            float qx = px - ex;
            float qy = py - ey;
            float r = (float) Math.sqrt(rx * rx + ry * ry);
            float q = (float) Math.sqrt(qx * qx + qy * qy);
            if (q < 1e-12f) {
                break;
            }
            tx = Math.min(1f, Math.max(0f, (qx * r / q + ex) / sizeX));
            ty = Math.min(1f, Math.max(0f, (qy * r / q + ey) / sizeY));
            float length = (float) Math.sqrt(tx * tx + ty * ty);
            if (length < 1e-12f) {
                break;
            }
            tx /= length;
            ty /= length;
        }
        float closestX = sizeX * (x < 0f ? -tx : tx);
        float closestY = sizeY * (y < 0f ? -ty : ty);
        out.distanceSquared = (closestX - x) * (closestX - x) + (closestY - y) * (closestY - y);
        out.inside = closestX * closestX + closestY * closestY > x * x + y * y;
    }
}
