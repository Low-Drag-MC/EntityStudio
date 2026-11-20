package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.ik.Trs;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * {@link RigHierarchy} under random sequences of everything that can be done to it, held to two things after every
 * step.
 *
 * <p><b>The two halves of a pair never disagree.</b> Of an element's local and global transform one may be stale;
 * never both, and where neither is, the global one is what the local one comes to under the parents.
 *
 * <p><b>Being lazy cannot be seen.</b> A second hierarchy is given the same steps and has every transform read after
 * each, so that it never has anything stale to be wrong about. The first, which is read only now and then, has to
 * hold the same transforms. This is what catches a write that reaches less far than it should because of what
 * happened to be stale.
 */
class RigHierarchyFuzzTest {

    private static final int SEEDS = 1500;
    private static final int STEPS = 40;

    private static final Field TRANSFORMS;
    private static final Field DIRTY;

    static {
        try {
            TRANSFORMS = RigHierarchy.class.getDeclaredField("transforms");
            TRANSFORMS.setAccessible(true);
            DIRTY = RigHierarchy.class.getDeclaredField("dirty");
            DIRTY.setAccessible(true);
        } catch (NoSuchFieldException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static float[][] transforms(RigHierarchy h) {
        try {
            return (float[][]) TRANSFORMS.get(h);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean[][] dirty(RigHierarchy h) {
        try {
            return (boolean[][]) DIRTY.get(h);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void theTwoHalvesOfAPairNeverDisagree() {
        for (int seed = 0; seed < SEEDS; seed++) {
            new Run(seed, true, false).play();
        }
    }

    @Test
    void beingLazyCannotBeSeen() {
        long steps = 0;
        long stale = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            Run run = new Run(seed, false, true);
            run.play();
            steps += run.log.size();
            stale += run.staleWhenCompared;
        }
        // that the comparison was of something: steps were taken, and transforms were stale when they were compared
        assertTrue(steps > SEEDS * STEPS / 2, "only " + steps + " steps applied");
        assertTrue(stale > steps * 4, "only " + stale + " stale transforms over " + steps + " steps");
    }

    // ------------------------------------------------------------------------------------------------ one run

    /** A hierarchy and the handles the steps are taken on. */
    private static final class Side {
        final RigHierarchy hierarchy = new RigHierarchy();
        final List<RigTransformElement> all = new ArrayList<>();
    }

    private static final class Run {
        final int seed;
        final boolean wide;
        final Random random;
        final Side lazy = new Side();
        /** Null when laziness is not being compared. */
        final Side eager;

        final List<String> log = new ArrayList<>();
        /** How many of the transforms compared so far the lazy side had still to work out. */
        long staleWhenCompared;

        /**
         * @param wide    whether transforms turn any way round and scale by half to one and a half; otherwise they
         *                keep within what leaves a blend of parents well away from collapsing, which is where two
         *                correct orders of the same sums drift apart
         * @param compare whether a second, never stale, hierarchy is kept alongside
         */
        Run(int seed, boolean wide, boolean compare) {
            this.seed = seed;
            this.wide = wide;
            this.random = new Random(seed);
            this.eager = compare ? new Side() : null;
            build();
        }

        Trs next() {
            Trs t = new Trs();
            t.translation.set(random.nextFloat() * 4 - 2, random.nextFloat() * 4 - 2, random.nextFloat() * 4 - 2);
            if (wide) {
                t.rotation.rotateY((float) (random.nextFloat() * Math.PI * 2)).rotateX(random.nextFloat() * 2 - 1);
                t.scale.set(0.5f + random.nextFloat());
            } else {
                t.rotation
                        .rotateY(random.nextFloat() * 1.4f - 0.7f)
                        .rotateX(random.nextFloat() * 0.8f - 0.4f)
                        .rotateZ(random.nextFloat() * 0.6f - 0.3f);
                t.scale.set(0.8f + random.nextFloat() * 0.4f);
            }
            return t;
        }

        void build() {
            int[] parents = new int[5];
            parents[0] = random.nextInt(3);
            parents[1] = random.nextInt(4);
            parents[2] = random.nextInt(5);
            parents[3] = random.nextInt(6);
            parents[4] = random.nextInt(7);
            Trs[] t = new Trs[10];
            for (int i = 0; i < t.length; i++) {
                t[i] = next();
            }
            for (Side side : sides()) {
                RigHierarchyController ctl = side.hierarchy.controller();
                List<RigTransformElement> all = side.all;
                all.add(ctl.addBone("root", null, t[0]));
                all.add(ctl.addBone("b1", all.get(0), t[1]));
                all.add(ctl.addBone("b2", all.get(1), t[2]));
                all.add(ctl.addNull("n1", all.get(parents[0]), t[3], false));
                all.add(ctl.addControl(
                        "c1",
                        all.get(parents[1]),
                        new RigControlSettings(RigControlType.EULER_TRANSFORM),
                        null,
                        t[4],
                        t[5]));
                all.add(ctl.addBone("b3", all.get(parents[2]), t[6]));
                all.add(ctl.addControl(
                        "c2",
                        all.get(parents[3]),
                        new RigControlSettings(RigControlType.EULER_TRANSFORM),
                        null,
                        t[7],
                        null));
                all.add(ctl.addNull("n2", all.get(parents[4]), t[8], true));
            }
            settle();
        }

        List<Side> sides() {
            return eager == null ? List.of(lazy) : List.of(lazy, eager);
        }

        void play() {
            for (int step = 0; step < STEPS; step++) {
                String what = step();
                if (what == null) {
                    continue;
                }
                log.add(what);
                String bad = disagreement(lazy.hierarchy);
                if (bad == null && eager != null) {
                    settle();
                    bad = difference();
                }
                if (bad != null) {
                    fail("seed " + seed + (wide ? " (wide)" : "") + ", step " + step + ": " + bad + "\n  "
                            + String.join("\n  ", log));
                }
            }
        }

        /** Reads everything on the eager side, so that nothing there is ever stale. */
        void settle() {
            if (eager == null) {
                return;
            }
            Trs scratch = new Trs();
            for (RigTransformElement e : eager.all) {
                for (RigTransformType type : RigTransformType.values()) {
                    eager.hierarchy.getTransform(e, type, scratch);
                    if (e instanceof RigControlElement control) {
                        eager.hierarchy.getControlOffsetTransform(control, type, scratch);
                        eager.hierarchy.getControlShapeTransform(control, type, scratch);
                    }
                }
            }
        }

        /** One random step, on every side alike. Null when the step drawn does not apply. */
        String step() {
            int index = random.nextInt(lazy.all.size());
            int op = random.nextInt(17);
            boolean flag = random.nextBoolean();
            RigTransformElement e = lazy.all.get(index);
            switch (op) {
                case 0 -> {
                    Trs value = next();
                    boolean initial = random.nextInt(6) == 0;
                    for (Side side : sides()) {
                        RigTransformElement x = side.all.get(index);
                        if (initial) {
                            side.hierarchy.setInitialLocalTransform(x, value, flag);
                        } else {
                            side.hierarchy.setLocalTransform(x, value, flag);
                        }
                    }
                    return (initial ? "setInitialLocal " : "setLocal ") + e + " affect=" + flag;
                }
                case 1 -> {
                    Trs value = next();
                    boolean initial = random.nextInt(6) == 0;
                    for (Side side : sides()) {
                        RigTransformElement x = side.all.get(index);
                        if (initial) {
                            side.hierarchy.setInitialGlobalTransform(x, value, flag);
                        } else {
                            side.hierarchy.setGlobalTransform(x, value, flag);
                        }
                    }
                    return (initial ? "setInitialGlobal " : "setGlobal ") + e + " affect=" + flag;
                }
                case 2 -> {
                    lazy.hierarchy.getGlobalTransform(e, new Trs());
                    return "readGlobal " + e;
                }
                case 3 -> {
                    lazy.hierarchy.getLocalTransform(e, new Trs());
                    return "readLocal " + e;
                }
                case 4 -> {
                    if (!(e instanceof RigControlElement control)) {
                        return null;
                    }
                    lazy.hierarchy.getControlOffsetTransform(
                            control,
                            flag ? RigTransformType.CURRENT_GLOBAL : RigTransformType.CURRENT_LOCAL,
                            new Trs());
                    lazy.hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, new Trs());
                    return "readOffsetAndShape " + e + " global=" + flag;
                }
                case 5 -> {
                    if (!(e instanceof RigControlElement)) {
                        return null;
                    }
                    Trs value = next();
                    RigTransformType type = RigTransformType.values()[random.nextInt(4)];
                    boolean affect = random.nextBoolean();
                    for (Side side : sides()) {
                        side.hierarchy.setControlOffsetTransform(
                                (RigControlElement) side.all.get(index), type, value, affect);
                    }
                    return "setOffset " + e + " " + type + " affect=" + affect;
                }
                case 6 -> {
                    int mask =
                            switch (random.nextInt(5)) {
                                case 0 -> RigElementType.BONE.mask;
                                case 1 -> RigElementType.CONTROL.mask;
                                case 2 -> RigElementType.NULL.mask;
                                case 3 -> RigElementType.BONE.mask | RigElementType.NULL.mask;
                                default -> RigElementType.ALL;
                            };
                    for (Side side : sides()) {
                        side.hierarchy.resetPoseToInitial(mask);
                    }
                    return "reset " + mask;
                }
                case 7 -> {
                    boolean[] written = new boolean[lazy.all.size()];
                    Trs[] values = new Trs[lazy.all.size()];
                    for (int i = 0; i < written.length; i++) {
                        written[i] = lazy.all.get(i) instanceof RigBoneElement && random.nextBoolean();
                        values[i] = next();
                    }
                    for (Side side : sides()) {
                        side.hierarchy.beginPoseWrite();
                        for (int i = 0; i < written.length; i++) {
                            if (written[i]) {
                                Trs t = values[i];
                                side.hierarchy.writeLocal(
                                        side.all.get(i),
                                        t.translation.x,
                                        t.translation.y,
                                        t.translation.z,
                                        t.rotation.x,
                                        t.rotation.y,
                                        t.rotation.z,
                                        t.rotation.w,
                                        t.scale.x,
                                        t.scale.y,
                                        t.scale.z);
                            }
                        }
                        side.hierarchy.endPoseWrite();
                    }
                    return "poseWrite";
                }
                case 8 -> {
                    if (!(e instanceof RigMultiParentElement multi) || multi.parentCount() == 0) {
                        return null;
                    }
                    int parent = random.nextInt(multi.parentCount());
                    float weight = random.nextFloat() < 0.3f ? 0f : 0.2f + random.nextFloat();
                    boolean initial = random.nextInt(6) == 0;
                    Boolean changed = null;
                    for (Side side : sides()) {
                        boolean did = side.hierarchy.setParentWeight(
                                (RigMultiParentElement) side.all.get(index),
                                parent,
                                new RigElementWeight(weight),
                                initial,
                                flag);
                        assertTrue(changed == null || changed == did, "both sides take the weight alike");
                        changed = did;
                    }
                    return "weight " + e + " parent " + parent + " = " + weight + (initial ? " initial" : "")
                            + " affect=" + flag + " -> " + changed;
                }
                case 9 -> {
                    if (!(e instanceof RigMultiParentElement)) {
                        return null;
                    }
                    int parent = random.nextInt(lazy.all.size());
                    Boolean changed = null;
                    for (Side side : sides()) {
                        boolean did = side.hierarchy.switchToParent(
                                (RigMultiParentElement) side.all.get(index), side.all.get(parent), false, flag);
                        assertTrue(changed == null || changed == did, "both sides switch alike");
                        changed = did;
                    }
                    return "switch " + e + " -> " + lazy.all.get(parent) + " affect=" + flag + " -> " + changed;
                }
                case 10 -> {
                    int parent = random.nextInt(5) == 0 ? -1 : random.nextInt(lazy.all.size());
                    Boolean changed = null;
                    for (Side side : sides()) {
                        boolean did = side.hierarchy
                                .controller()
                                .setParent(side.all.get(index), parent < 0 ? null : side.all.get(parent), flag);
                        assertTrue(changed == null || changed == did, "both sides reparent alike");
                        changed = did;
                    }
                    return "setParent " + e + " -> " + (parent < 0 ? null : lazy.all.get(parent)) + " maintain=" + flag
                            + " -> " + changed;
                }
                case 11 -> {
                    if (!(e instanceof RigMultiParentElement)) {
                        return null;
                    }
                    int parent = random.nextInt(lazy.all.size());
                    float weight = random.nextFloat() < 0.5f ? 0f : 0.2f + random.nextFloat();
                    Boolean changed = null;
                    for (Side side : sides()) {
                        boolean did = side.hierarchy
                                .controller()
                                .addParent(side.all.get(index), side.all.get(parent), weight, flag);
                        assertTrue(changed == null || changed == did, "both sides add the parent alike");
                        changed = did;
                    }
                    return "addParent " + e + " -> " + lazy.all.get(parent) + " weight=" + weight + " maintain=" + flag
                            + " -> " + changed;
                }
                case 12 -> {
                    if (e.parentCount() == 0) {
                        return null;
                    }
                    int parent = random.nextInt(e.parentCount());
                    RigTransformElement removed = e.parent(parent);
                    for (Side side : sides()) {
                        RigTransformElement x = side.all.get(index);
                        side.hierarchy.controller().removeParent(x, x.parent(parent), flag);
                    }
                    return "removeParent " + e + " -/- " + removed + " maintain=" + flag;
                }
                case 13 -> {
                    if (!(e instanceof RigControlElement)) {
                        return null;
                    }
                    float by = random.nextFloat() - 0.5f;
                    float turn = random.nextFloat() * 40f - 20f;
                    for (Side side : sides()) {
                        RigControlElement control = (RigControlElement) side.all.get(index);
                        RigControlValue value = side.hierarchy.getControlValue(
                                control, RigControlValueType.CURRENT, new RigControlValue());
                        value.values[0] += by;
                        value.values[4] += turn;
                        side.hierarchy.setControlValue(control, value, RigControlValueType.CURRENT);
                    }
                    return "nudgeValue " + e;
                }
                case 14 -> {
                    if (!(e instanceof RigControlElement)) {
                        return null;
                    }
                    Trs value = next();
                    boolean initial = random.nextBoolean();
                    for (Side side : sides()) {
                        side.hierarchy.setControlShapeTransform(
                                (RigControlElement) side.all.get(index),
                                flag
                                        ? (initial ? RigTransformType.INITIAL_GLOBAL : RigTransformType.CURRENT_GLOBAL)
                                        : (initial ? RigTransformType.INITIAL_LOCAL : RigTransformType.CURRENT_LOCAL),
                                value);
                    }
                    return "setShape " + e + " global=" + flag + " initial=" + initial;
                }
                case 15 -> {
                    lazy.hierarchy.getInitialGlobalTransform(e, new Trs());
                    lazy.hierarchy.getInitialLocalTransform(e, new Trs());
                    return "readInitial " + e;
                }
                default -> {
                    if (!(e instanceof RigMultiParentElement)) {
                        return null;
                    }
                    Boolean changed = null;
                    for (Side side : sides()) {
                        boolean did =
                                side.hierarchy.switchToWorldSpace((RigMultiParentElement) side.all.get(index), false);
                        assertTrue(changed == null || changed == did, "both sides park alike");
                        changed = did;
                    }
                    if (lazy.all.size() == 8) {
                        // the world's reference was made by the first of these: one more element to draw
                        for (Side side : sides()) {
                            side.all.add(side.hierarchy.worldSpaceReference());
                        }
                    }
                    return "park " + e + " -> " + changed;
                }
            }
        }

        // -------------------------------------------------------------------------------------- the two checks

        /** The first pair whose two halves are both stale, or both clean and not one fact; null for none. */
        static String disagreement(RigHierarchy h) {
            RigHierarchy clone = new RigHierarchy();
            clone.copyFrom(h);
            boolean[][] d = dirty(h);
            float[][] stored = transforms(h);
            boolean[][] cloneDirty = dirty(clone);
            List<int[]> checks = new ArrayList<>();
            for (int i = 0; i < h.size(); i++) {
                if (!(h.get(i) instanceof RigTransformElement e)) {
                    continue;
                }
                int[] slots = slots(e);
                int[] cloneSlots = slots((RigTransformElement) clone.get(i));
                for (int part = 0; part < slots.length; part++) {
                    for (int local = 0; local <= 1; local++) {
                        int global = local | 2;
                        boolean localClean = !d[local][slots[part]];
                        boolean globalClean = !d[global][slots[part]];
                        if (!localClean && !globalClean) {
                            return "both halves stale: " + e + " " + PARTS[part] + (local == 0 ? " initial" : "");
                        }
                        if (localClean && globalClean) {
                            cloneDirty[global][cloneSlots[part]] = true;
                            checks.add(new int[] {i, part, global});
                        }
                    }
                }
            }
            for (int[] check : checks) {
                RigTransformElement e = (RigTransformElement) h.get(check[0]);
                RigTransformElement ce = (RigTransformElement) clone.get(check[0]);
                RigTransformType type = RigTransformType.values()[check[2]];
                Trs recomputed = read(clone, ce, check[1], type);
                Trs kept = load(stored[check[2]], slots(e)[check[1]]);
                if (!close(kept, recomputed)) {
                    return e + " " + PARTS[check[1]] + " " + type + " is kept as " + kept
                            + " but its local half comes to " + recomputed;
                }
            }
            return null;
        }

        /** The first transform the lazy side holds that the never-stale side does not; null for none. */
        String difference() {
            RigHierarchy clone = new RigHierarchy();
            clone.copyFrom(lazy.hierarchy);
            boolean[][] stale = dirty(lazy.hierarchy);
            for (int i = 0; i < lazy.all.size(); i++) {
                int[] original = slots(lazy.all.get(i));
                RigTransformElement mine = (RigTransformElement) clone.get(lazy.all.get(i).index);
                RigTransformElement theirs = eager.all.get(i);
                for (int part = 0; part < slots(mine).length; part++) {
                    for (RigTransformType type : RigTransformType.values()) {
                        if (stale[type.ordinal()][original[part]]) {
                            staleWhenCompared++;
                        }
                        Trs a = read(clone, mine, part, type);
                        Trs b = read(eager.hierarchy, theirs, part, type);
                        if (!close(a, b)) {
                            return mine + " " + PARTS[part] + " " + type + " is " + a + " read lazily but " + b
                                    + " when nothing is ever stale";
                        }
                    }
                }
            }
            return null;
        }
    }

    private static final String[] PARTS = {"pose", "offset", "shape"};

    private static int[] slots(RigTransformElement e) {
        return e instanceof RigControlElement c ? new int[] {c.slot, c.offsetSlot, c.shapeSlot} : new int[] {e.slot};
    }

    private static Trs read(RigHierarchy h, RigTransformElement e, int part, RigTransformType type) {
        return switch (part) {
            case 0 -> h.getTransform(e, type, new Trs());
            case 1 -> h.getControlOffsetTransform((RigControlElement) e, type, new Trs());
            default -> h.getControlShapeTransform((RigControlElement) e, type, new Trs());
        };
    }

    private static Trs load(float[] a, int slot) {
        Trs t = new Trs();
        int at = slot * RigHierarchy.STRIDE;
        t.translation.set(a[at], a[at + 1], a[at + 2]);
        t.rotation.set(a[at + 3], a[at + 4], a[at + 5], a[at + 6]);
        t.scale.set(a[at + 7], a[at + 8], a[at + 9]);
        return t;
    }

    /** Equal to within what forty steps of single-precision sums drift, relative to how big the numbers are. */
    private static boolean close(Trs a, Trs b) {
        float size = 1f + Math.max(a.translation.length(), b.translation.length());
        if (a.translation.distance(b.translation) > 2e-3f * size) {
            return false;
        }
        if (Math.abs(a.rotation.dot(b.rotation)) < 1f - 2e-3f) {
            return false;
        }
        float scale = 1f + Math.max(a.scale.length(), b.scale.length());
        return a.scale.distance(b.scale) <= 2e-3f * scale;
    }
}
