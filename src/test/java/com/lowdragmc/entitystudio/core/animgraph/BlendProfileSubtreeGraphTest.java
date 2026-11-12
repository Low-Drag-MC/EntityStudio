package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * <b>What {@code includeChildren} and entry order mean once the skeleton is actually posed</b>, on a
 * rig that has more than one branch.
 *
 * <h2>⚠️ Why this exists separately from {@link BlendProfileGraphTest}</h2>
 *
 * <p>Every other graph-level test runs on {@code skeleton3()}, which is the chain
 * {@code root → spine → arm}. On a chain:
 *
 * <ul>
 *   <li>{@code arm} is a leaf, so {@code includeChildren} on it reaches <b>nothing extra</b>;</li>
 *   <li>"everything below {@code spine}" and "{@code arm}" are the same set, so a table that
 *       expanded subtrees and one that ignored the flag give the same answer; and</li>
 *   <li>a bone "outside the subtree" can only be an <b>ancestor</b>, which is a much weaker witness
 *       than a sibling limb.</li>
 * </ul>
 *
 * <p>So an implementation that dropped {@code includeChildren} between the compiler and the pose
 * passed the entire graph suite. The flag was proved only against {@code BlendProfile.expand} in
 * isolation — which is the half that was never in doubt.
 *
 * <p>Everything here is therefore asserted on a <b>posed humanoid</b>: a named bone, a descendant of
 * it, and a bone on the other arm, in one assertion each.
 */
class BlendProfileSubtreeGraphTest {

    private static final float EPS = 1e-3f;

    /**
     * <pre>
     * root ─ spine ─ chest ─┬─ arm_l ─ forearm_l ─ hand_l
     *                       └─ arm_r ─ forearm_r ─ hand_r
     * </pre>
     */
    private static final String[] BONES = {
        "root", "spine", "chest", "arm_l", "forearm_l", "hand_l", "arm_r", "forearm_r", "hand_r"
    };

    private static final int[] PARENTS = {-1, 0, 1, 2, 3, 4, 2, 6, 7};

    private static Skeleton rig(BlendProfile... all) {
        Joint[] joints = new Joint[BONES.length];
        for (int i = 0; i < BONES.length; i++) {
            joints[i] = new Joint(BONES[i], PARENTS[i]);
        }
        Map<String, BlendProfile> byName = new LinkedHashMap<>();
        for (BlendProfile profile : all) {
            byName.put(profile.name(), profile);
        }
        return new Skeleton(joints, new LocalPose(joints.length), byName);
    }

    /** One clip putting the same translation-x on <b>every</b> bone, so any of them can be read. */
    private static Clip everyBone(String name, float value) {
        Track[] tracks = new Track[BONES.length];
        for (int i = 0; i < BONES.length; i++) {
            tracks[i] =
                    new Track(BONES[i], TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                        value, 0, 0, value, 0, 0
                    });
        }
        return new Clip(name, 1f, true, tracks, Clip.NO_NOTIFIES, null);
    }

    private static float posed(AnimGraphInstance instance, String bone) {
        LocalPose pose = new LocalPose(BONES.length);
        instance.evaluate(pose);
        for (int i = 0; i < BONES.length; i++) {
            if (BONES[i].equals(bone)) {
                return pose.tx(i);
            }
        }
        throw new IllegalArgumentException("no such bone on the test rig: " + bone);
    }

    // ================================================================== layered blend

    /** base ── Layered Blend Per Bone (one Blend Mask layer at full weight) ── out. */
    private static IRGraph masked(String maskRef) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode layered = g.add(
                NodeTypeIds.LAYERED_BLEND_PER_BONE,
                opts("layers", 1, "blendMode", "BlendMask", "layer0.mask", maskRef));
        IRNode base = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "base"));
        IRNode layer = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "layer"));
        g.wire(base, "pose", layered, "base");
        g.wire(layer, "pose", layered, "blend0");
        g.wire(layered, "pose", out, "result");
        return g.build();
    }

    private static AnimGraphInstance layerOver(BlendProfile mask) {
        // ⚠️ 2 and 8, not 0 and 1: with a base of 0 a mask weight of anything times the layer looks
        // the same as "the layer replaced it", and several wrong blends land on 0 or 1 by accident.
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(masked(mask.name())),
                        rig(mask),
                        resolver(everyBone("base", 2f), everyBone("layer", 8f)))
                .newInstance();
        instance.update(0f);
        return instance;
    }

    @Test
    void includeChildrenReachesADescendantOnceItIsPosed() {
        BlendProfile mask = new BlendProfile(
                "upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("arm_l", 1f, true)));
        AnimGraphInstance instance = layerOver(mask);
        assertEquals(8f, posed(instance, "arm_l"), EPS, "the bone the mask names");
        assertEquals(8f, posed(instance, "forearm_l"), EPS, "its child");
        assertEquals(8f, posed(instance, "hand_l"), EPS, "and its grandchild");
        assertEquals(2f, posed(instance, "arm_r"), EPS, "the other arm is untouched");
        assertEquals(2f, posed(instance, "chest"), EPS, "and so is the parent it hangs off");
    }

    @Test
    void withoutTheFlagOnlyTheNamedBoneMoves() {
        // the mirror of the test above with one boolean changed — the pair is what pins the flag,
        // because on a chain rig both of them pass whatever the flag does
        BlendProfile mask = new BlendProfile(
                "upper", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("arm_l", 1f, false)));
        AnimGraphInstance instance = layerOver(mask);
        assertEquals(8f, posed(instance, "arm_l"), EPS, "the bone the mask names");
        assertEquals(2f, posed(instance, "forearm_l"), EPS, "its child is NOT in it");
        assertEquals(2f, posed(instance, "hand_l"), EPS);
    }

    @Test
    void theWholeArmExceptTheHand() {
        // ⚠️ The shape the whole ordered-entry design exists for, and the one an author reaches for
        // first. Nothing else in the suite poses it: order is tested against expand(), and the graph
        // tests have no rig deep enough to have an "except" on.
        BlendProfile mask = new BlendProfile(
                "armNoHand",
                BlendProfileMode.BLEND_MASK,
                List.of(new BlendProfile.Entry("arm_l", 1f, true), new BlendProfile.Entry("hand_l", 0f, true)));
        AnimGraphInstance instance = layerOver(mask);
        assertEquals(8f, posed(instance, "arm_l"), EPS);
        assertEquals(8f, posed(instance, "forearm_l"), EPS);
        assertEquals(2f, posed(instance, "hand_l"), EPS, "the later entry took the hand back out");
    }

    @Test
    void theSameTwoEntriesInTheOtherOrderKeepTheHand() {
        // the control: if order were not being honoured, this would agree with the test above
        BlendProfile mask = new BlendProfile(
                "armNoHand",
                BlendProfileMode.BLEND_MASK,
                List.of(new BlendProfile.Entry("hand_l", 0f, true), new BlendProfile.Entry("arm_l", 1f, true)));
        AnimGraphInstance instance = layerOver(mask);
        assertEquals(8f, posed(instance, "hand_l"), EPS, "the whole-arm entry came later and won");
    }

    @Test
    void aGradedSubtreeGivesEveryBoneInItTheSameShare() {
        BlendProfile mask = new BlendProfile(
                "half", BlendProfileMode.BLEND_MASK, List.of(new BlendProfile.Entry("arm_l", 0.25f, true)));
        AnimGraphInstance instance = layerOver(mask);
        // 2 + 0.25 * (8 - 2) = 3.5, which no on/off implementation can produce
        assertEquals(3.5f, posed(instance, "arm_l"), EPS);
        assertEquals(3.5f, posed(instance, "hand_l"), EPS, "the flag carries the VALUE, not just membership");
        assertEquals(2f, posed(instance, "arm_r"), EPS);
    }

    // ================================================================== transitions

    /** A ─(go)→ B over one second, with a blend profile on the transition. */
    private static IRGraph machine(String profileRef) {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));

        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", "go"));
        rule.wire(get, "out", result, "in");
        sm.nest("rule-ab", rule.build());
        // LINEAR on purpose, as in BlendProfileGraphTest: these are factor numbers, not curve readings
        sm.wire(
                a,
                "out",
                b,
                "in",
                opts(
                        "duration",
                        1f,
                        "hasExitTime",
                        false,
                        "exitTime",
                        1f,
                        "priority",
                        0,
                        "blendProfile",
                        profileRef,
                        "blendMode",
                        "LINEAR"),
                "rule-ab");

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode node = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(node, "pose", out, "result");
        g.nest(node.id().toString(), sm.build());
        g.var("go", VarType.BOOL, 0f);
        return g.build();
    }

    private static AnimGraphInstance crossing(BlendProfile profile) {
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(machine(profile.name())),
                        rig(profile),
                        resolver(everyBone("a", 0f), everyBone("b", 10f)))
                .newInstance();
        instance.update(0f);
        instance.setBool(instance.paramIndex("go"), true);
        instance.update(0f); // fires the transition without advancing it
        return instance;
    }

    @Test
    void aTimeFactorSubtreeArrivesEarlyAllTheWayDownTheLimb() {
        // the left arm takes half the transition's time; everything else takes all of it
        BlendProfile fast = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm_l", 0.5f, true)));
        AnimGraphInstance instance = crossing(fast);
        instance.update(0.5f);
        assertEquals(10f, posed(instance, "arm_l"), EPS, "there at half time");
        assertEquals(10f, posed(instance, "forearm_l"), EPS);
        assertEquals(10f, posed(instance, "hand_l"), EPS, "the subtree came with it");
        assertEquals(5f, posed(instance, "arm_r"), EPS, "the other arm is halfway, as usual");
        assertEquals(5f, posed(instance, "spine"), EPS);
    }

    @Test
    void aTimeFactorSubtreeCanHaveAnExceptionToo() {
        // "the arm arrives early, but the hand keeps the ordinary timing" — order in a transition,
        // which nothing else poses
        BlendProfile fast = new BlendProfile(
                "fastArmSlowHand",
                BlendProfileMode.TIME_FACTOR,
                List.of(new BlendProfile.Entry("arm_l", 0.5f, true), new BlendProfile.Entry("hand_l", 1f, true)));
        AnimGraphInstance instance = crossing(fast);
        instance.update(0.5f);
        assertEquals(10f, posed(instance, "forearm_l"), EPS, "still early");
        assertEquals(5f, posed(instance, "hand_l"), EPS, "put back on the transition's own clock");
    }

    @Test
    void aWeightFactorSubtreeScalesEveryBoneInIt() {
        BlendProfile heavy = new BlendProfile(
                "heavyArm", BlendProfileMode.WEIGHT_FACTOR, List.of(new BlendProfile.Entry("arm_l", 2f, true)));
        AnimGraphInstance instance = crossing(heavy);
        instance.update(0.25f);
        assertEquals(5f, posed(instance, "arm_l"), EPS, "twice the transition's own weight");
        assertEquals(5f, posed(instance, "hand_l"), EPS);
        assertEquals(2.5f, posed(instance, "arm_r"), EPS);
    }

    @Test
    void withoutTheFlagATransitionProfileMovesOneBoneAlone() {
        BlendProfile fast = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm_l", 0.5f, false)));
        AnimGraphInstance instance = crossing(fast);
        instance.update(0.5f);
        assertEquals(10f, posed(instance, "arm_l"), EPS);
        assertEquals(5f, posed(instance, "forearm_l"), EPS, "its child kept the ordinary timing");
    }
}
