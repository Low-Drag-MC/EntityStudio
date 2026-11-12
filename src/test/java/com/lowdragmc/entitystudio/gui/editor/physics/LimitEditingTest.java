package com.lowdragmc.entitystudio.gui.editor.physics;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** <b>A joint's limits written and dragged</b> (doc 56 §17.12, 2c-2): the four wordings, and the dots on the cone and fan. */
class LimitEditingTest {

    @Test
    void eachWordingReadsBackAsItselfOnceWrittenAndKeepsWhatItCan() {
        ConstraintProfile p = new ConstraintProfile();
        p.swing1Motion = JointMotion.LIMITED;
        p.swing1Limit = 30;
        p.swing2Motion = JointMotion.FREE;
        assertEquals(LimitWording.THREE_ANGLES, LimitWording.of(p));

        LimitWording.CONE.applyTo(p);
        assertEquals(LimitWording.CONE, LimitWording.of(p));
        assertEquals(45, p.swing1Limit, "the wider of the two: a free swing counts as UE's 45");
        assertEquals(p.swing1Limit, p.swing2Limit);

        p.swing1Limit = 20;
        p.swing2Limit = 35;
        LimitWording.PATCH.applyTo(p);
        assertEquals(LimitWording.PATCH, LimitWording.of(p));
        assertEquals(SwingShape.PYRAMID, p.swingShape, "a patch is each swing on its own");
        assertEquals(20, p.swing1Limit, "its two swings as they were");
        assertEquals(35, p.swing2Limit);

        p.lowerTwistLimit = 0;
        p.upperTwistLimit = 130;
        LimitWording.HINGE.applyTo(p);
        assertEquals(LimitWording.HINGE, LimitWording.of(p));
        assertEquals(JointMotion.LOCKED, p.swing1Motion);
        assertEquals(130, p.upperTwistLimit, "the twist range it had");

        ConstraintProfile before = p.copy();
        LimitWording.THREE_ANGLES.applyTo(p);
        assertEquals(before, p, "the three angles change nothing");
    }

    private static Vector3f inPlane(LimitHandles.Kind kind, float degrees) {
        double a = Math.toRadians(degrees);
        return switch (kind) {
            case SWING1 -> new Vector3f((float) Math.cos(a), (float) Math.sin(a), 0);
            case SWING2 -> new Vector3f((float) Math.cos(a), 0, (float) -Math.sin(a));
            case TWIST_LOWER, TWIST_UPPER -> new Vector3f(0, (float) Math.cos(a), (float) Math.sin(a));
        };
    }

    @Test
    void aSwingDotSetsItsLimitToTheCursorsAngleEitherWayRound() {
        ConstraintProfile p = new ConstraintProfile();
        ConstraintProfile before = p.copy();
        LimitHandles.Handle swing1 = new LimitHandles.Handle("j", LimitHandles.Kind.SWING1, -1);
        LimitHandles.set(p, before, swing1, inPlane(LimitHandles.Kind.SWING1, -30), false);
        assertEquals(30, p.swing1Limit, 1e-3f, "the lower dot pulled to −30° is a 30° limit");
        LimitHandles.Handle swing2 = new LimitHandles.Handle("j", LimitHandles.Kind.SWING2, 1);
        LimitHandles.set(p, before, swing2, inPlane(LimitHandles.Kind.SWING2, 70), false);
        assertEquals(70, p.swing2Limit, 1e-3f);
        // and the dot is drawn where the limit now is
        Vector3f drawn = LimitHandles.direction(swing2, p);
        assertTrue(drawn.distance(inPlane(LimitHandles.Kind.SWING2, 70)) < 1e-4f, "drawn at " + drawn);
    }

    @Test
    void aTwistEndMovesTheOtherWithItAboutTheMiddleOrAloneWithAlt() {
        ConstraintProfile before = new ConstraintProfile();
        before.lowerTwistLimit = -20;
        before.upperTwistLimit = 40;
        LimitHandles.Handle upper = new LimitHandles.Handle("j", LimitHandles.Kind.TWIST_UPPER, 1);

        ConstraintProfile both = before.copy();
        LimitHandles.set(both, before, upper, inPlane(LimitHandles.Kind.TWIST_UPPER, 60), false);
        assertEquals(60, both.upperTwistLimit, 1e-3f);
        assertEquals(-40, both.lowerTwistLimit, 1e-3f, "the middle stays at 10°");

        ConstraintProfile one = before.copy();
        LimitHandles.set(one, before, upper, inPlane(LimitHandles.Kind.TWIST_UPPER, 60), true);
        assertEquals(60, one.upperTwistLimit, 1e-3f);
        assertEquals(-20, one.lowerTwistLimit, 1e-3f, "with Alt the lower end stays");

        ConstraintProfile past = before.copy();
        past.upperTwistLimit = 170;
        LimitHandles.set(past, past.copy(), upper, inPlane(LimitHandles.Kind.TWIST_UPPER, -170), true);
        assertEquals(
                180, past.upperTwistLimit, 1e-3f, "past 180 the nearest way round, held at 180 — not back to −170");
    }
}
