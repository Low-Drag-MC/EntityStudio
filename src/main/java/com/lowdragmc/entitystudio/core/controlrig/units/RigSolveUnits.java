package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What a rig's graph asks of the rig itself and its surroundings, and the solvers that move a limb: how long the
 * frame was, where the rig stands in the world, reach a chain for a goal, draw a mark for whoever is looking.
 *
 * @implNote Unreal's {@code RigUnit_FABRIKItemArray}, {@code RigUnit_DeltaTime}, {@code RigUnit_ToWorldSpace} and the
 *     debug draw units.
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

    // ------------------------------------------------------------------------------------------------ saying

    /**
     * Says something for whoever is looking at the rig: a bone it expected and did not find, a leg it will not walk.
     * The same text is kept once however often it is said, so a node that says the same thing every frame costs
     * nothing but the looking.
     *
     * @param text     what to say
     * @param severity how much it matters
     */
    @RigUnit(id = "debug.report", name = "Report", category = "Debug", keywords = "log,warn,print,message")
    public static void report(
            String text,
            @RigUnit.Pin(value = "WARNING") RigContext.Severity severity,
            @RigUnit.Context RigContext context) {
        context.report(severity, text);
    }

    // ------------------------------------------------------------------------------------------------ drawing

    /**
     * Draws a point for whoever is looking at the rig. Costs nothing when nobody is.
     *
     * @param position where, in the rig's space
     * @param color    as 0xAARRGGBB
     * @param size     how big, in pixels
     */
    @RigUnit(id = "debug.draw_point", name = "Draw Point", category = "Debug")
    public static void drawPoint(
            Vector3fc position,
            @RigUnit.Pin(value = "-1") int color,
            @RigUnit.Pin(value = "6") float size,
            @RigUnit.Context RigContext context) {
        if (context.draw().isEnabled()) {
            context.draw().point(position, color, size);
        }
    }
}
