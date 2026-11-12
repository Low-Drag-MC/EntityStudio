package com.lowdragmc.entitystudio.core.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/** The four conditions and the four effects — Unreal's {@code UpdateSwitchOffConditions}, transcribed. */
class SwitchOffConditionsTest {

    private static final Vector3d ORIGIN = new Vector3d();

    private static ConditionContext at(float x, float y, float z) {
        return new ConditionContext(ORIGIN, 0f, new Vector3d(x, y, z), 0f, null);
    }

    @Test
    void distanceOnThreeKindsOfAxes() {
        DistanceCondition all = new DistanceCondition(
                SwitchOffEffect.CANCEL_WARPING, DistanceCondition.Op.LESS_THAN, DistanceCondition.Axes.ALL, 5f);
        assertTrue(all.check(at(3f, 0f, 3f)));
        assertFalse(all.check(at(3f, 4f, 3f)), "5.8 away");
        DistanceCondition flat = new DistanceCondition(
                SwitchOffEffect.CANCEL_WARPING,
                DistanceCondition.Op.LESS_THAN,
                DistanceCondition.Axes.IGNORE_VERTICAL,
                5f);
        assertTrue(flat.check(at(3f, 40f, 3f)), "height ignored");
        DistanceCondition vertical = new DistanceCondition(
                SwitchOffEffect.CANCEL_WARPING,
                DistanceCondition.Op.GREATER_THAN,
                DistanceCondition.Axes.ONLY_VERTICAL,
                2f);
        assertTrue(vertical.check(at(0f, -3f, 0f)));
        assertFalse(vertical.check(at(30f, 1f, 0f)));
        assertTrue(all.describe().contains("< 5"));
        assertTrue(all.isValid());
        assertFalse(
                new DistanceCondition(
                                SwitchOffEffect.CANCEL_WARPING,
                                DistanceCondition.Op.LESS_THAN,
                                DistanceCondition.Axes.ALL,
                                1f,
                                false,
                                0)
                        .isValid(),
                "measures against nothing");
    }

    @Test
    void angleToTheLocation() {
        // the body faces +z; a location at +x is 90° off, one at +z is dead ahead
        AngleToTargetCondition wide = new AngleToTargetCondition(
                SwitchOffEffect.PAUSE_WARPING, AngleToTargetCondition.Op.GREATER_THAN, 45f, true);
        assertTrue(wide.check(at(5f, 0f, 0f)));
        assertFalse(wide.check(at(0f, 0f, 5f)));
        assertFalse(wide.check(at(0f, 50f, 5f)), "horizontal only");
        AngleToTargetCondition full = new AngleToTargetCondition(
                SwitchOffEffect.PAUSE_WARPING, AngleToTargetCondition.Op.GREATER_THAN, 45f, false);
        assertTrue(full.check(at(0f, 50f, 5f)), "straight up counts");
        assertEquals(0f, wide.measure(at(0f, 0f, 0f)), 1e-6f, "a coincident location is no angle");
    }

    @Test
    void compositeAndScript() {
        SwitchOffCondition near = new DistanceCondition(
                SwitchOffEffect.CANCEL_WARPING, DistanceCondition.Op.LESS_THAN, DistanceCondition.Axes.ALL, 2f);
        SwitchOffCondition behind = new AngleToTargetCondition(
                SwitchOffEffect.CANCEL_WARPING, AngleToTargetCondition.Op.GREATER_THAN, 90f, true);
        CompositeCondition either =
                new CompositeCondition(SwitchOffEffect.CANCEL_WARPING, near, CompositeCondition.LogicOp.OR, behind);
        CompositeCondition both =
                new CompositeCondition(SwitchOffEffect.CANCEL_WARPING, near, CompositeCondition.LogicOp.AND, behind);
        assertTrue(either.check(at(1f, 0f, 0f)), "near");
        assertTrue(either.check(at(0f, 0f, -9f)), "behind");
        assertFalse(both.check(at(1f, 0f, 0f)));
        assertTrue(both.check(at(0f, 0f, -1f)));
        assertTrue(either.describe().contains("OR"));
        assertFalse(
                new CompositeCondition(
                                SwitchOffEffect.CANCEL_WARPING,
                                near,
                                CompositeCondition.LogicOp.AND,
                                new ScriptCondition(SwitchOffEffect.CANCEL_WARPING, "x", false, 0))
                        .isValid(),
                "one invalid side");

        ScriptCondition script = new ScriptCondition(SwitchOffEffect.CANCEL_WARPING, "stop");
        assertFalse(script.check(at(0f, 0f, 0f)), "nothing answers: never holds");
        ConditionContext answered =
                new ConditionContext(ORIGIN, 0f, new Vector3d(), 0f, (event, ctx) -> event.equals("stop"));
        assertTrue(script.check(answered));
        assertFalse(new ScriptCondition(SwitchOffEffect.CANCEL_WARPING, "").check(answered), "no event named");
    }

    @Test
    void theFourEffectsOnATargetSet() {
        WarpTargetSet targets = new WarpTargetSet();
        targets.addOrUpdate(WarpTarget.following("follow", 3, "", true, OffsetDirection.WORLD, null, 0f)
                .resolvedFrom(1f, 0f, 0f, 0f, 0f, 0f, 0f));
        targets.addOrUpdate(WarpTarget.at("gone", 1f, 0f, 0f));
        targets.addOrUpdate(WarpTarget.at("paused", 1f, 0f, 0f));
        targets.addOrUpdate(WarpTarget.at("untouched", 50f, 0f, 0f));
        SwitchOffConditions conditions = new SwitchOffConditions();
        SwitchOffCondition near = new DistanceCondition(
                SwitchOffEffect.CANCEL_FOLLOW, DistanceCondition.Op.LESS_THAN, DistanceCondition.Axes.ALL, 2f);
        conditions.add("follow", near);
        conditions.add(
                "gone",
                new DistanceCondition(
                        SwitchOffEffect.CANCEL_WARPING,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        2f));
        conditions.add(
                "paused",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_WARPING, DistanceCondition.Op.LESS_THAN, DistanceCondition.Axes.ALL, 2f));
        conditions.add(
                "paused",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_ROOT_MOTION,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        1.5f));
        conditions.add(
                "untouched",
                new DistanceCondition(
                        SwitchOffEffect.CANCEL_WARPING,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        2f));
        assertEquals(1, conditions.of("follow").size());

        conditions.evaluate(targets, ORIGIN, 0f, EntityLocator.NONE, null);

        assertFalse(targets.find("follow").isFollowing(), "cancel follow: frozen where it was");
        assertEquals(1f, targets.find("follow").x());
        assertNull(targets.find("gone"), "cancel warping: removed");
        assertTrue(conditions.of("gone").isEmpty(), "with its conditions");
        assertTrue(targets.find("paused").warpingPaused());
        assertTrue(targets.find("paused").rootMotionPaused());
        assertFalse(targets.find("untouched").warpingPaused());
        assertEquals(50f, targets.find("untouched").x());

        // the pauses are re-judged every tick: further away, they clear
        targets.addOrUpdate(targets.find("paused").withTransform(10d, 0d, 0d, 0f));
        conditions.evaluate(targets, ORIGIN, 0f, EntityLocator.NONE, null);
        assertFalse(targets.find("paused").warpingPaused());
        assertFalse(targets.find("paused").rootMotionPaused());
        assertTrue(conditions.remove("paused"));
        assertFalse(conditions.remove("paused"));
    }

    /**
     * <b>Whether a body would let go of a target, asked without letting go</b> — what a server holds the steering
     * client's aim to ({@code MotionWarpingIntentBlock.hold}): a {@code Cancel Warping} condition that holds there, and
     * nothing else; nothing is cancelled, frozen or marked by asking.
     */
    @Test
    void wouldLetGoIsAskedWithoutLettingGo() {
        SwitchOffConditions conditions = new SwitchOffConditions();
        conditions.add(
                "Target",
                new DistanceCondition(
                        SwitchOffEffect.CANCEL_WARPING,
                        DistanceCondition.Op.GREATER_THAN,
                        DistanceCondition.Axes.IGNORE_VERTICAL,
                        12f));
        conditions.add(
                "Target",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_WARPING,
                        DistanceCondition.Op.GREATER_THAN,
                        DistanceCondition.Axes.ALL,
                        1f));
        conditions.add("Target", new ScriptCondition(SwitchOffEffect.CANCEL_WARPING, "stop"));

        conditions.add(
                "Paused",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_WARPING,
                        DistanceCondition.Op.GREATER_THAN,
                        DistanceCondition.Axes.ALL,
                        1f));
        // judged once for real, so what asking would mark has something to overwrite
        WarpTargetSet near = new WarpTargetSet();
        near.addOrUpdate(WarpTarget.at("Target", 0.5f, 0f, 0f));
        conditions.evaluate(near, ORIGIN, 0f, EntityLocator.NONE, null);
        List<SwitchOffConditions.Judged> before = conditions.judged();

        assertFalse(
                conditions.wouldCancel(WarpTarget.at("Target", 11f, 40f, 0f), ORIGIN, 0f, EntityLocator.NONE),
                "eleven across the ground, whatever the height: kept — and a pause is no letting go");
        assertTrue(
                conditions.wouldCancel(WarpTarget.at("Target", 13f, 0f, 0f), ORIGIN, 0f, EntityLocator.NONE),
                "thirteen: let go of");
        assertFalse(
                conditions.wouldCancel(WarpTarget.at("Way", 13f, 0f, 0f), ORIGIN, 0f, EntityLocator.NONE),
                "a name with no conditions: kept");
        assertEquals(3, conditions.of("Target").size(), "nothing was removed by asking");
        assertEquals(before, conditions.judged(), "nor marked");

        assertTrue(conditions.canLetGo("Target"), "a Cancel Warping on it: something can let go of it");
        assertFalse(conditions.canLetGo("Paused"), "a pause alone cannot");
        assertFalse(conditions.canLetGo("Way"), "nor nothing");
    }

    @Test
    void aConditionMayMeasureAgainstAnotherEntity() {
        WarpTargetSet targets = new WarpTargetSet();
        targets.addOrUpdate(WarpTarget.at("t", 100f, 0f, 0f));
        SwitchOffConditions conditions = new SwitchOffConditions();
        conditions.add(
                "t",
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_WARPING,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        2f,
                        false,
                        9));
        EntityLocator nearby = (id, bone, out) -> {
            if (id != 9) {
                return false;
            }
            out[0] = 1f;
            out[1] = out[2] = out[3] = 0f;
            return true;
        };
        conditions.evaluate(targets, ORIGIN, 0f, nearby, null);
        assertTrue(targets.find("t").warpingPaused(), "the other entity is a block away, the target a hundred");
        conditions.evaluate(targets, ORIGIN, 0f, EntityLocator.NONE, null);
        assertFalse(targets.find("t").warpingPaused(), "no answer for the entity: the condition is skipped");
        assertTrue(conditions.toString().contains("distance"));
        conditions.clear();
        assertTrue(conditions.isEmpty());
    }
}
