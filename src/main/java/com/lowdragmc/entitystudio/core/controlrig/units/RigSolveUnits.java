package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What a rig's graph asks of the rig's surroundings, and the solver that reaches a chain for a goal: where the rig
 * stands in the world, what a line through the world runs into.
 *
 * @implNote Unreal's {@code RigUnit_FABRIKItemArray}, {@code RigUnit_ToWorldSpace} and {@code RigUnit_WorldCollision}.
 *     Unreal traces against a channel, a list of object types or a collision profile, six nodes in all; the world
 *     here is asked one question, what is solid, so there is a sphere trace and a line trace. A trace's ball is
 *     scaled with the rig into the world, and the normal it gives is of length one, which Unreal's are not for a
 *     rig that is scaled.
 */
public final class RigSolveUnits {

    private RigSolveUnits() {}

    // ------------------------------------------------------------------------------------------------ the rig

    /** A transform in the rig's space as it is in the world. */
    @RigUnit(id = "rig.to_world", name = "To World", category = "Rig", pure = true)
    public static void toWorld(Trs transform, @RigUnit.Out Trs world, @RigUnit.Context RigContext context) {
        context.toWorld(transform, world);
    }

    /** A transform in the world as it is in the rig's space. */
    @RigUnit(id = "rig.from_world", name = "From World", category = "Rig", pure = true)
    public static void fromWorld(Trs world, @RigUnit.Out Trs transform, @RigUnit.Context RigContext context) {
        context.toRig(world, transform);
    }

    /** A place in the rig's space as it is in the world. */
    @RigUnit(id = "rig.to_world_location", name = "To World (Location)", category = "Rig", pure = true)
    public static void toWorldLocation(
            Vector3fc location, @RigUnit.Out Vector3f world, @RigUnit.Context RigContext context) {
        context.toWorldPosition(world.set(location));
    }

    /** A place in the world as it is in the rig's space. */
    @RigUnit(id = "rig.from_world_location", name = "From World (Location)", category = "Rig", pure = true)
    public static void fromWorldLocation(
            Vector3fc world, @RigUnit.Out Vector3f location, @RigUnit.Context RigContext context) {
        context.toRigPosition(location.set(world));
    }

    /** A rotation in the rig's space as it is in the world. */
    @RigUnit(id = "rig.to_world_rotation", name = "To World (Rotation)", category = "Rig", pure = true)
    public static void toWorldRotation(
            Quaternionfc rotation, @RigUnit.Out Quaternionf world, @RigUnit.Context RigContext context) {
        context.toWorldRotation(world.set(rotation));
    }

    /** A rotation in the world as it is in the rig's space. */
    @RigUnit(id = "rig.from_world_rotation", name = "From World (Rotation)", category = "Rig", pure = true)
    public static void fromWorldRotation(
            Quaternionfc world, @RigUnit.Out Quaternionf rotation, @RigUnit.Context RigContext context) {
        context.toRigRotation(rotation.set(world));
    }

    // ------------------------------------------------------------------------------------------------ solvers

    /** What {@link #fabrik} remembers: the chain's elements as last found, and the solver's own working room. */
    public static final class FabrikState {
        final RigIk.FabrikWork work = new RigIk.FabrikWork();
        RigTransformElement[] chain = new RigTransformElement[0];
        RigElementKey[] keys = new RigElementKey[0];
        int count;
        boolean whole;

        @Nullable
        RigHierarchy hierarchy;

        int topology = -1;

        /**
         * Finds the chain's elements again when the rig's elements or the keys handed in have changed.
         *
         * @return whether there is a chain to solve: two elements or more, every one of them there
         */
        boolean resolve(RigHierarchy h, RigArray items) {
            int size = items.size();
            boolean same = hierarchy == h && topology == h.topologyVersion() && count == size;
            for (int i = 0; same && i < size; i++) {
                same = keys[i].equals(items.get(i));
            }
            if (!same) {
                hierarchy = h;
                topology = h.topologyVersion();
                if (chain.length < size) {
                    chain = Arrays.copyOf(chain, size);
                    keys = Arrays.copyOf(keys, size);
                }
                count = size;
                // a chain with a link missing is no chain: left alone, and looked for again when the rig changes
                whole = size >= 2;
                for (int i = 0; i < size; i++) {
                    RigElementKey key = items.get(i);
                    keys[i] = key;
                    if (h.find(key) instanceof RigTransformElement transform) {
                        chain[i] = transform;
                    } else {
                        whole = false;
                    }
                }
            }
            return whole;
        }
    }

    /**
     * Reaches a chain of elements for a goal: moves its joints onto a line to the goal and turns each one to face
     * the next. Any number of joints, no limits on them: the chain flows as a whole, which suits a tail, a tentacle,
     * a leg of many joints.
     *
     * @param items               the chain, the end that stays put first and the end that reaches last
     * @param effector            where the reaching end should be, in the rig's space
     * @param precision           how near is near enough, in the rig's units
     * @param weight              how much of the solve to apply: 0 leaves the chain alone, 1 is all of it
     * @param propagateToChildren  whether what hangs under the chain moves with it
     * @param maxIterations        the most passes to make over the chain
     * @param setEffectorTransform whether the reaching end is then put where the goal is, turned and sized as the
     *                             goal is, even where the chain could not reach
     */
    @RigUnit(id = "ik.fabrik", name = "Basic FABRIK", category = "IK", keywords = "ik,reach,chain,solver")
    public static void fabrik(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            Trs effector,
            @RigUnit.Pin(value = "0.01") float precision,
            @RigUnit.Pin(value = "1") float weight,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.Pin(value = "10") int maxIterations,
            @RigUnit.Pin(value = "true") boolean setEffectorTransform,
            @RigUnit.State FabrikState state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (!state.resolve(h, items)) {
            return;
        }
        RigIk.fabrik(
                h,
                state.chain,
                state.count,
                effector,
                precision,
                weight,
                propagateToChildren,
                maxIterations,
                setEffectorTransform,
                state.work);
    }

    // -------------------------------------------------------------------------------------------- the world

    /** What a trace works in: its two ends in the world, and what the world answers. */
    public static final class Trace {
        final Vector3f start = new Vector3f();
        final Vector3f end = new Vector3f();
        final RigWorld.Hit hit = new RigWorld.Hit();
    }

    /**
     * Moves a ball through the world from one place to another and says where it first touches something solid:
     * the ground under a foot, a wall in front of a hand. Asked once a run however many read it.
     *
     * @param start       where the ball starts, in the rig's space
     * @param end         where it is headed, in the rig's space
     * @param radius      how big the ball is, in the rig's units; nothing for a line
     * @param hit         whether it touched anything
     * @param hitLocation where it touched, in the rig's space
     * @param hitNormal   which way the thing it touched faces there
     */
    @RigUnit(
            id = "world.sphere_trace",
            name = "Sphere Trace",
            category = "Collision",
            keywords = "sweep,ray,ground,floor,cast",
            pure = true,
            varying = true)
    public static void sphereTrace(
            Vector3fc start,
            Vector3fc end,
            @RigUnit.Pin(value = "0.05") float radius,
            @RigUnit.Out BoolRef hit,
            @RigUnit.Out Vector3f hitLocation,
            @RigUnit.Out Vector3f hitNormal,
            @RigUnit.State Trace state,
            @RigUnit.Context RigContext context) {
        context.toWorldPosition(state.start.set(start));
        context.toWorldPosition(state.end.set(end));
        // the ball is as big in the world as the rig is
        float inWorld = Math.max(radius, 0f) * Math.abs(context.toWorldTransform().scale.x);
        hit.value = context.world().sweepSphere(state.start, state.end, inWorld, state.hit);
        if (hit.value) {
            context.toRigPosition(hitLocation.set(state.hit.location));
            context.toRigDirection(hitNormal.set(state.hit.normal));
            if (hitNormal.lengthSquared() > 1e-12f) {
                hitNormal.normalize();
            }
        } else {
            hitLocation.zero();
            hitNormal.set(0f, 1f, 0f);
        }
    }

    /**
     * Draws a line through the world from one place to another and says where it first meets something solid.
     * Asked once a run however many read it.
     *
     * @param start       where the line starts, in the rig's space
     * @param end         where it ends, in the rig's space
     * @param hit         whether it met anything
     * @param hitLocation where it met it, in the rig's space
     * @param hitNormal   which way the thing it met faces there
     */
    @RigUnit(
            id = "world.line_trace",
            name = "Line Trace",
            category = "Collision",
            keywords = "ray,ground,floor,cast",
            pure = true,
            varying = true)
    public static void lineTrace(
            Vector3fc start,
            Vector3fc end,
            @RigUnit.Out BoolRef hit,
            @RigUnit.Out Vector3f hitLocation,
            @RigUnit.Out Vector3f hitNormal,
            @RigUnit.State Trace state,
            @RigUnit.Context RigContext context) {
        sphereTrace(start, end, 0f, hit, hitLocation, hitNormal, state, context);
    }
}
