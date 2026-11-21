package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import java.util.ArrayList;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The solver that reaches several ends of one branching set of bones for several goals at once: both hands of a
 * body with one spine, every tip of a branching tail.
 *
 * @implNote Unreal's {@code RigUnit_MultiFABRIK}. Where this departs from it:
 *     <ul>
 *       <li>The ends and their goals are two lists, and the root and the ends are named by key, where Unreal has a
 *           list of pairs and bone names.
 *       <li>The bones are found again when the rig, the root or the ends change, and their lengths are measured
 *           each time, where Unreal keeps both from the first time it ran.
 *       <li>A bone with several of the solved bones under it is turned by the turns of all of them together;
 *           Unreal turns it by each in turn, one on top of another.
 *     </ul>
 */
public final class RigMultiFabrikUnits {

    private RigMultiFabrikUnits() {}

    private static final float SMALL = 1e-8f;

    /** What {@link #multiFabrik} remembers: the bones from the root out to each end, and room to work in. */
    public static final class Tree {
        @Nullable
        private RigHierarchy hierarchy;

        private int topology = -1;

        @Nullable
        private RigElementKey root;

        private final RigArray effectors = new RigArray(RigElementKey.TYPE);

        /** The bones, each after the one it hangs under; the root first. */
        final ArrayList<RigTransformElement> bones = new ArrayList<>();

        int[] parent = new int[0];
        int[] children = new int[0];
        /** For each bone, which goal is its, or {@code -1}. */
        int[] goal = new int[0];

        float[] length = new float[0];
        int[] reached = new int[0];
        Vector3f[] position = new Vector3f[0];
        Vector3f[] gathered = new Vector3f[0];
        Trs[] current = new Trs[0];
        Quaternionf[] turned = new Quaternionf[0];
        final ArrayList<RigTransformElement> path = new ArrayList<>();
        final Vector3f direction = new Vector3f();
        final Vector3f was = new Vector3f();
        final Vector3f rootAt = new Vector3f();
        final Quaternionf swing = new Quaternionf();
        final Trs solved = new Trs();

        /** Finds the bones again when the rig, the root or the ends have changed. */
        void resolve(RigHierarchy h, RigElementKey rootKey, RigArray ends, RigContext context) {
            if (hierarchy == h && topology == h.topologyVersion() && rootKey.equals(root) && effectors.sameAs(ends)) {
                return;
            }
            hierarchy = h;
            topology = h.topologyVersion();
            root = rootKey;
            effectors.set(ends);
            bones.clear();
            RigTransformElement top = h.findTransform(rootKey);
            if (top == null) {
                if (rootKey.isValid()) {
                    context.report(RigContext.Severity.WARNING, "Multi Effector FABRIK: the rig has no " + rootKey);
                }
                return;
            }
            bones.add(top);
            int count = ends.size();
            int[] ofEnd = new int[count];
            for (int e = 0; e < count; e++) {
                RigElementKey key = ends.get(e);
                ofEnd[e] = -1;
                // from the end up to the root; an end that does not hang under the root is left out
                path.clear();
                RigTransformElement at = h.findTransform(key);
                while (at != null && at != top) {
                    path.add(at);
                    at = at.firstParent();
                }
                if (at == null || path.isEmpty()) {
                    context.report(
                            RigContext.Severity.WARNING,
                            "Multi Effector FABRIK: " + key + " does not hang under " + rootKey);
                    continue;
                }
                for (int i = path.size() - 1; i >= 0; i--) {
                    if (!bones.contains(path.get(i))) {
                        bones.add(path.get(i));
                    }
                }
                ofEnd[e] = bones.indexOf(path.get(0));
            }
            int size = bones.size();
            parent = new int[size];
            children = new int[size];
            goal = new int[size];
            length = new float[size];
            reached = new int[size];
            position = new Vector3f[size];
            gathered = new Vector3f[size];
            current = new Trs[size];
            turned = new Quaternionf[size];
            for (int i = 0; i < size; i++) {
                parent[i] = i == 0 ? -1 : bones.indexOf(bones.get(i).firstParent());
                goal[i] = -1;
                position[i] = new Vector3f();
                gathered[i] = new Vector3f();
                current[i] = new Trs();
                turned[i] = new Quaternionf();
            }
            for (int i = 1; i < size; i++) {
                children[parent[i]]++;
            }
            for (int e = 0; e < count; e++) {
                if (ofEnd[e] >= 0) {
                    goal[ofEnd[e]] = e;
                }
            }
        }
    }

    /**
     * Reaches several ends of a branching set of bones for a goal each, at once. Every bone from the root out to
     * each end is moved; where the bones branch, the branch is pulled to where its ends between them would have
     * it. The root stays where it is and is not turned; the ends are moved and keep how they are turned. A bone
     * that is an end with other ends under it is not reached for a goal of its own.
     *
     * @param rootBone            the bone they all hang under, which stays put
     * @param effectorItems       the ends
     * @param effectorLocations   where each end should be, in the rig's space; another number of them does nothing
     * @param precision           how near is near enough, in the rig's units
     * @param propagateToChildren whether what hangs under the bones moves with them
     * @param maxIterations       how many passes to make
     */
    @RigUnit(
            id = "ik.multi_fabrik",
            name = "Multi Effector FABRIK",
            category = "IK",
            keywords = "ik,reach,chain,solver,branch,several")
    public static void multiFabrik(
            RigElementKey rootBone,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray effectorItems,
            @RigUnit.Pin(elements = Vector3f.class) RigArray effectorLocations,
            @RigUnit.Pin(value = "0.01") float precision,
            @RigUnit.Pin(value = "true") boolean propagateToChildren,
            @RigUnit.Pin(value = "4") int maxIterations,
            @RigUnit.State Tree state,
            @RigUnit.Context RigContext context) {
        if (effectorItems.size() != effectorLocations.size()) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Multi Effector FABRIK: " + effectorLocations.size() + " locations for " + effectorItems.size()
                            + " effectors");
            return;
        }
        RigHierarchy h = context.hierarchy();
        state.resolve(h, rootBone, effectorItems, context);
        int size = state.bones.size();
        if (size < 2) {
            return;
        }
        Vector3f[] position = state.position;
        int[] parent = state.parent;
        for (int i = 0; i < size; i++) {
            h.getGlobalTransform(state.bones.get(i), state.current[i]);
            position[i].set(state.current[i].translation);
            state.length[i] = i == 0 ? 0f : position[i].distance(position[parent[i]]);
        }
        state.rootAt.set(position[0]);
        float near = precision * precision;
        for (int pass = 0, passes = Math.max(maxIterations, 0); pass < passes; pass++) {
            // from the ends in: each end to its goal, each bone to where what is under it would have it
            for (int i = 0; i < size; i++) {
                state.gathered[i].zero();
                state.reached[i] = 0;
            }
            for (int i = size - 1; i >= 1; i--) {
                if (state.reached[i] > 0) {
                    position[i].set(state.gathered[i]).div(state.reached[i]);
                } else if (state.goal[i] >= 0) {
                    Vector3f goal = effectorLocations.get(state.goal[i]);
                    if (position[i].distanceSquared(goal) > near) {
                        position[i].set(goal);
                    }
                }
                int p = parent[i];
                direction(position[p], position[i], state.current[p].translation, state.current[i].translation, state);
                state.gathered[p].add(position[i]).fma(state.length[i], state.direction);
                state.reached[p]++;
            }
            // the root is where it was, and from it out every bone at its own length again
            position[0].set(state.rootAt);
            for (int i = 1; i < size; i++) {
                int p = parent[i];
                direction(position[i], position[p], state.current[i].translation, state.current[p].translation, state);
                position[i].set(position[p]).fma(state.length[i], state.direction);
            }
        }
        // each bone turned as the bones under it have swung round it
        for (int i = 0; i < size; i++) {
            state.turned[i].set(0f, 0f, 0f, 0f);
        }
        for (int i = 1; i < size; i++) {
            int p = parent[i];
            state.was.set(state.current[i].translation).sub(state.current[p].translation);
            state.direction.set(position[i]).sub(position[p]);
            if (state.was.lengthSquared() < SMALL || state.direction.lengthSquared() < SMALL) {
                state.swing.identity();
            } else {
                state.swing.rotationTo(state.was.normalize(), state.direction.normalize());
            }
            Quaternionf sum = state.turned[p];
            float side = sum.dot(state.swing) < 0f ? -1f : 1f;
            sum.set(
                    sum.x + state.swing.x * side,
                    sum.y + state.swing.y * side,
                    sum.z + state.swing.z * side,
                    sum.w + state.swing.w * side);
        }
        for (int i = 1; i < size; i++) {
            state.solved.set(state.current[i]);
            state.solved.translation.set(position[i]);
            if (state.children[i] > 0 && state.turned[i].lengthSquared() > SMALL) {
                state.turned[i]
                        .normalize()
                        .mul(state.solved.rotation, state.solved.rotation)
                        .normalize();
            }
            h.setGlobalTransform(state.bones.get(i), state.solved, propagateToChildren);
        }
    }

    /** The way from {@code from} to {@code to}, of length one; as the bones stood when the two are in one place. */
    private static void direction(Vector3f to, Vector3f from, Vector3f toWas, Vector3f fromWas, Tree state) {
        state.direction.set(to).sub(from);
        if (state.direction.lengthSquared() < SMALL) {
            state.direction.set(toWas).sub(fromWas);
        }
        if (state.direction.lengthSquared() < SMALL) {
            state.direction.set(1f, 0f, 0f);
        } else {
            state.direction.normalize();
        }
    }
}
