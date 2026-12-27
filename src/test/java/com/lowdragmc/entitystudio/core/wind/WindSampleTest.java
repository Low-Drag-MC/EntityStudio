package com.lowdragmc.entitystudio.core.wind;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The wind at a point from the sources reaching it (doc 72 §4.8), against numbers worked by hand from Unreal's
 * {@code FScene::GetWindParameters_GameThread} and {@code FWindSourceSceneProxy::GetWindParameters}: a weighted average
 * of speed, gusts and direction, the direction made a unit vector again, strength a weight and not a gain.
 */
class WindSampleTest {

    private static final float EPS = 1e-6f;

    @Test
    void withNoSourceTheAirIsStillAndTheDirectionIsPlusX() {
        WindSample wind = new WindSample().begin().finish();
        assertWind(wind, 1, 0, 0, 0);
        assertEquals(0, wind.sources());
        assertEquals(new Vector3f(), wind.velocity(new Vector3f()));
    }

    @Test
    void oneDirectionalSourceBlowsAtItsSpeedWhateverItsStrength() {
        WindSample wind = new WindSample().begin();
        wind.addDirectional(0, 0, 1, 0.1f, 5, 0.1f, 0.2f);
        wind.finish();
        assertWind(wind, 0, 0, 1, 5);
        assertEquals(0.1f, wind.minGustAmount, EPS);
        assertEquals(0.2f, wind.maxGustAmount, EPS);
        assertEquals(new Vector3f(0, 0, 5), wind.velocity(new Vector3f()));
    }

    @Test
    void aSourceThatAnswersNoNumberIsLeftOut() {
        WindSample wind = new WindSample().begin();
        wind.addDirectional(0, 0, 1, 1, 5, 0.1f, 0.2f);
        wind.addDirectional(Float.NaN, 0, 0, 1, 5, 0.1f, 0.2f);
        wind.addDirectional(1, 0, 0, 1, Float.POSITIVE_INFINITY, 0.1f, 0.2f);
        wind.addDirectional(1, 0, 0, Float.NaN, 5, 0.1f, 0.2f);
        assertWind(wind.finish(), 0, 0, 1, 5);
    }

    /** (4·1 + 8·3) / 4 = 7; direction (1, 0, 3) / 4, normalised (1, 0, 3) / √10; gusts (0.1 + 0.9) / 4, (0.2 + 1.8) / 4. */
    @Test
    void twoDirectionalSourcesAverageByStrength() {
        WindSample wind = new WindSample().begin();
        wind.addDirectional(1, 0, 0, 1, 4, 0.1f, 0.2f);
        wind.addDirectional(0, 0, 1, 3, 8, 0.1f, 0.2f);
        wind.finish();
        float root10 = (float) Math.sqrt(10);
        assertWind(wind, 1 / root10, 0, 3 / root10, 7);
        assertEquals(0.1f, wind.minGustAmount, EPS);
        assertEquals(0.2f, wind.maxGustAmount, EPS);
        assertEquals(2, wind.sources());

        WindSample gusts = new WindSample().begin();
        gusts.addDirectional(1, 0, 0, 1, 4, 0.1f, 0.2f);
        gusts.addDirectional(0, 0, 1, 3, 8, 0.3f, 0.6f);
        gusts.finish();
        assertEquals(0.25f, gusts.minGustAmount, EPS);
        assertEquals(0.5f, gusts.maxGustAmount, EPS);
    }

    /** R 10, strength 2, speed 6, at (3, 4, 0): d 5, falloff 1 − 25 / 100 = 0.75 → 4.5; weight (10 − 5) / 10 · 2 = 1. */
    @Test
    void aPointSourceBlowsOutwardFallingOffWithTheSquareOfTheDistance() {
        WindSample wind = new WindSample().begin();
        assertEquals(true, wind.addPoint(3, 4, 0, 2, 6, 0.2f, 0.4f, 10));
        wind.finish();
        assertWind(wind, 0.6f, 0.8f, 0, 4.5f);
        assertEquals(0.15f, wind.minGustAmount, EPS);
        assertEquals(0.3f, wind.maxGustAmount, EPS);
    }

    /** With a directional (0, 0, 1) at strength 1 and speed 2: (2 + 4.5) / 2 = 3.25; (0.6, 0.8, 1) / √2. */
    @Test
    void aPointSourceAndADirectionalOneAverageByTheirWeights() {
        WindSample wind = new WindSample().begin();
        wind.addDirectional(0, 0, 1, 1, 2, 0, 0);
        wind.addPoint(3, 4, 0, 2, 6, 0, 0, 10);
        wind.finish();
        float root2 = (float) Math.sqrt(2);
        assertWind(wind, 0.6f / root2, 0.8f / root2, 1 / root2, 3.25f);
    }

    /** A point source halfway out has half its strength as its weight: against a directional of the same weight. */
    @Test
    void aPointSourcesWeightFallsLinearlyToItsRadius() {
        WindSample wind = new WindSample().begin();
        wind.addDirectional(0, 0, 1, 1, 0, 0, 0);
        wind.addPoint(5, 0, 0, 2, 0, 0, 0, 10); // weight (10 − 5) / 10 · 2 = 1
        wind.finish();
        float root2 = (float) Math.sqrt(2);
        assertWind(wind, 1 / root2, 0, 1 / root2, 0);
    }

    @Test
    void pastItsRadiusAPointSourceIsNotThere() {
        WindSample wind = new WindSample().begin();
        assertEquals(false, wind.addPoint(11, 0, 0, 2, 6, 0, 0, 10));
        wind.finish();
        assertWind(wind, 1, 0, 0, 0);
        assertEquals(0, wind.sources());
    }

    /** On its edge it reaches the point at no weight: a source counted, nothing to average, no direction. */
    @Test
    void sourcesThatReachAtNoStrengthLeaveNoDirection() {
        WindSample edge = new WindSample().begin();
        assertEquals(true, edge.addPoint(10, 0, 0, 2, 6, 0, 0, 10));
        edge.finish();
        assertWind(edge, 0, 0, 0, 0);
        assertEquals(1, edge.sources());

        WindSample weightless = new WindSample().begin();
        weightless.addDirectional(0, 0, 1, 0, 6, 0, 0);
        weightless.finish();
        assertWind(weightless, 0, 0, 0, 0);
    }

    @Test
    void atAPointSourcesCentreItAddsItsSpeedButNoDirection() {
        WindSample wind = new WindSample().begin();
        wind.addDirectional(0, 0, 1, 1, 2, 0, 0);
        wind.addPoint(0, 0, 0, 1, 4, 0, 0, 10);
        wind.finish();
        assertWind(wind, 0, 0, 1, 3);
    }

    @Test
    void aPointSourceWithNoRadiusReachesNothing() {
        WindSample wind = new WindSample().begin();
        assertEquals(false, wind.addPoint(0, 0, 0, 1, 4, 0, 0, 0));
        wind.finish();
        assertWind(wind, 1, 0, 0, 0);
    }

    private static void assertWind(WindSample wind, float x, float y, float z, float speed) {
        assertEquals(x, wind.directionX, EPS, "direction x");
        assertEquals(y, wind.directionY, EPS, "direction y");
        assertEquals(z, wind.directionZ, EPS, "direction z");
        assertEquals(speed, wind.speed, EPS, "speed");
    }
}
