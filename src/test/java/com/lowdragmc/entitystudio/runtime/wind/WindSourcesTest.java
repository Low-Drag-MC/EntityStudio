package com.lowdragmc.entitystudio.runtime.wind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The wind a level's sources make at a point (doc 72 §4.8), each source read where its object stands. The sources
 * stand on trees in no level here, whose space is the level's; putting them into their level's list as they switch on
 * and off is {@code ClothGameTest}'s.
 */
class WindSourcesTest {

    private static final float EPS = 1e-5f;

    private static WindSourceComponent source(float x, float y, float z, Quaternionf turn) {
        ESObject root = new ESObject("root");
        PrefabInstance.in(ESAssets.NONE).adopt(root);
        ESObject object = new ESObject("wind");
        root.addChild(object);
        object.transform().localPosition(x, y, z);
        object.transform().localRotation(turn);
        return object.addComponent(new WindSourceComponent());
    }

    @Test
    void withNoSourcesTheAirIsStill() {
        WindSample wind = new WindSample();
        new WindSources(null).windAt(3, 4, 5, wind);
        assertEquals(0, wind.speed, EPS);
        assertEquals(1, wind.directionX, EPS);
        assertEquals(0, wind.sources());
    }

    /** A quarter turn right of north (doc 84). */
    private static Quaternionf east() {
        return new Quaternionf().rotateY((float) (-Math.PI / 2));
    }

    /** Unturned, an object's front, −Z, is north (doc 84). */
    @Test
    void anUnturnedSourceBlowsNorth() {
        WindSourceComponent breeze = source(0, 0, 0, new Quaternionf());
        breeze.setSpeed(4);
        WindSources winds = new WindSources(null);
        winds.add(breeze);
        WindSample wind = new WindSample();
        winds.windAt(0, 0, 0, wind);
        Vector3f velocity = wind.velocity(new Vector3f());
        assertEquals(0, velocity.x, EPS);
        assertEquals(0, velocity.y, EPS);
        assertEquals(-4, velocity.z, EPS);
    }

    /** Its object turned a quarter right: its forward, −Z, is the level's +X there. */
    @Test
    void aDirectionalSourceBlowsAlongItsObjectsForward() {
        WindSourceComponent breeze = source(7, 2, -3, east());
        breeze.setSpeed(4);
        WindSources winds = new WindSources(null);
        winds.add(breeze);
        WindSample wind = new WindSample();
        winds.windAt(100, 64, 100, wind);
        Vector3f velocity = wind.velocity(new Vector3f());
        assertEquals(4, velocity.x, EPS);
        assertEquals(0, velocity.y, EPS);
        assertEquals(0, velocity.z, EPS);
    }

    /** At (10, 0, 0) with radius 10, strength 2, speed 6, asked at (13, 4, 0): 5 away, 6 · (1 − 25/100) = 4.5, outward. */
    @Test
    void aPointSourceBlowsOutFromItsObject() {
        WindSourceComponent gust = source(10, 0, 0, new Quaternionf());
        gust.setWindType(WindSourceType.POINT);
        gust.setRadius(10);
        gust.setStrength(2);
        gust.setSpeed(6);
        WindSources winds = new WindSources(null);
        winds.add(gust);
        WindSample wind = new WindSample();
        winds.windAt(13, 4, 0, wind);
        assertEquals(4.5f, wind.speed, EPS);
        assertEquals(0.6f, wind.directionX, EPS);
        assertEquals(0.8f, wind.directionY, EPS);
        winds.windAt(21, 0, 0, wind);
        assertEquals(0, wind.speed, EPS, "past its radius it reaches nothing");
        assertEquals(0, wind.sources());
    }

    /**
     * Two directional winds, strengths 1 and 3, speeds 4 and 8, along +X and +Z: 7 blocks a second along
     * {@code (1, 0, 3) / √10}. One of them switched off, the other blows alone at its own speed.
     */
    @Test
    void sourcesAverageByStrengthAndOneSwitchedOffBlowsNothing() {
        WindSourceComponent east = source(0, 0, 0, east());
        east.setStrength(1);
        east.setSpeed(4);
        WindSourceComponent south = source(0, 0, 0, new Quaternionf().rotateY((float) Math.PI));
        south.setStrength(3);
        south.setSpeed(8);
        WindSources winds = new WindSources(null);
        winds.add(east);
        winds.add(south);
        WindSample wind = new WindSample();
        winds.windAt(0, 0, 0, wind);
        float root10 = (float) Math.sqrt(10);
        assertEquals(7, wind.speed, EPS);
        assertEquals(1 / root10, wind.directionX, EPS);
        assertEquals(3 / root10, wind.directionZ, EPS);

        south.setEnabled(false);
        assertFalse(south.isActive());
        winds.windAt(0, 0, 0, wind);
        assertEquals(4, wind.speed, EPS, "only the one left on");
        assertEquals(1, wind.directionX, EPS);
        assertEquals(1, wind.sources());
    }

    /**
     * A source of a mod's own, blowing round the level's middle: alone it blows its own way, beside a component both
     * are averaged, and where it says it does not blow, or once it is taken out, it is as if it were not there.
     */
    @Test
    void aSourceOfAModsOwnBlowsBesideTheComponents() {
        boolean[] blows = {true};
        WindSource whirl = new WindSource() {
            @Override
            public boolean blowsIn(@Nullable Level level) {
                return blows[0];
            }

            @Override
            public void addTo(WindSample out, double x, double y, double z, float partialTicks) {
                float r = (float) Math.sqrt(x * x + z * z);
                if (r > 0 && r < 20) {
                    out.addDirectional((float) z / r, 0, (float) -x / r, 1, r, 0, 0);
                }
            }
        };
        WindSources winds = new WindSources(null);
        winds.add(whirl);
        winds.add(whirl);
        assertEquals(1, winds.sources().size(), "in it once");
        WindSample wind = new WindSample();
        winds.windAt(3, 0, 0, wind);
        assertEquals(3, wind.speed, EPS);
        assertEquals(-1, wind.directionZ, EPS);
        winds.windAt(0, 0, 5, wind);
        assertEquals(5, wind.speed, EPS);
        assertEquals(1, wind.directionX, EPS);

        WindSourceComponent breeze = source(0, 0, 0, east());
        breeze.setStrength(1);
        breeze.setSpeed(1);
        winds.add(breeze);
        winds.windAt(0, 0, 5, wind);
        assertEquals(3, wind.speed, EPS, "the two averaged");
        assertEquals(2, wind.sources());
        winds.windAt(0, 0, 50, wind);
        assertEquals(1, wind.speed, EPS, "past the whirl the breeze is alone");

        blows[0] = false;
        winds.windAt(0, 0, 5, wind);
        assertEquals(1, wind.speed, EPS);
        blows[0] = true;
        winds.remove(whirl);
        winds.windAt(0, 0, 5, wind);
        assertEquals(1, wind.sources());
    }

    /** An object scaled to nothing (an animation hiding a part) still faces somewhere: no NaN in the wind. */
    @Test
    void aSourceScaledToNothingStillBlowsItsWay() {
        WindSourceComponent breeze = source(0, 0, 0, east());
        breeze.owner().transform().localScale(0, 0, 0);
        breeze.setSpeed(3);
        WindSources winds = new WindSources(null);
        winds.add(breeze);
        WindSample wind = new WindSample();
        winds.windAt(0, 0, 0, wind);
        assertTrue(Float.isFinite(wind.directionX + wind.directionY + wind.directionZ), "a direction");
        assertEquals(3, wind.speed, EPS);
    }

    @Test
    void theSettersKeepTheirValuesSensible() {
        WindSourceComponent source = source(0, 0, 0, new Quaternionf());
        source.setStrength(-1);
        assertEquals(0, source.strength(), "a weight is never below 0");
        source.setRadius(0);
        assertEquals(WindSourceComponent.MIN_RADIUS, source.radius());
        source.setWindType(null);
        assertEquals(WindSourceType.DIRECTIONAL, source.windType());
    }

    /** What is no number, or no finite one, is taken as nothing: a script's one bad value must not reach the level. */
    @Test
    void theSettersKeepOutWhatIsNoNumber() {
        WindSourceComponent source = source(0, 0, 0, new Quaternionf());
        for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            source.setSpeed(bad);
            assertEquals(0, source.speed(), "speed " + bad);
            source.setMinimumGustAmount(bad);
            assertEquals(0, source.minimumGustAmount(), "min gust " + bad);
            source.setMaximumGustAmount(bad);
            assertEquals(0, source.maximumGustAmount(), "max gust " + bad);
            source.setStrength(bad);
            assertEquals(0, source.strength(), "strength " + bad);
            source.setRadius(bad);
            assertTrue(
                    Float.isFinite(source.radius()) && source.radius() >= WindSourceComponent.MIN_RADIUS,
                    "radius " + bad + ": " + source.radius());
        }
        source.setSpeed(-3);
        assertEquals(-3, source.speed(), "a speed below 0 blows the other way, as it does for Unreal");
    }

    /**
     * One of two sources told no number for each of its settings in turn: the wind where both reach is what it is with
     * that setting at 0 (the largest radius there is, for the radius), worked out here by Unreal's average — the good
     * one along +X at 4, strength 1, gusts 0.1 / 0.2; the bad one a point wind a block east of the origin, asked about
     * at {@code (0, 0, 3)}: √10 away, out along {@code (−1, 0, 3) / √10}.
     */
    @Test
    void oneSourceToldNoNumberLeavesTheOthersWind() {
        WindSourceComponent good = source(0, 0, 0, east());
        good.setSpeed(4);
        good.setStrength(1);
        WindSourceComponent bad = source(1, 0, 0, new Quaternionf());
        bad.setWindType(WindSourceType.POINT);
        bad.setRadius(10);
        WindSources winds = new WindSources(null);
        winds.add(good);
        winds.add(bad);
        WindSample wind = new WindSample();
        double d = Math.sqrt(10);
        double outX = -1 / d, outZ = 3 / d;
        // what the bad one is left with for each: speed, min gust, max gust, strength, radius
        double[][] left = {
            {0, 0.1f, 0.2f, 1, 10},
            {2, 0, 0.2f, 1, 10},
            {2, 0.1f, 0, 1, 10},
            {2, 0.1f, 0.2f, 0, 10},
            {2, 0.1f, 0.2f, 1, Float.MAX_VALUE}
        };
        for (int setting = 0; setting < 5; setting++) {
            bad.setStrength(1);
            bad.setSpeed(2);
            bad.setMinimumGustAmount(0.1f);
            bad.setMaximumGustAmount(0.2f);
            bad.setRadius(10);
            switch (setting) {
                case 0 -> bad.setSpeed(Float.NaN);
                case 1 -> bad.setMinimumGustAmount(Float.NaN);
                case 2 -> bad.setMaximumGustAmount(Float.NaN);
                case 3 -> bad.setStrength(Float.POSITIVE_INFINITY);
                default -> bad.setRadius(Float.POSITIVE_INFINITY);
            }
            winds.windAt(0, 0, 3, wind);
            double[] l = left[setting];
            double radius = l[4];
            double falloff = 1 - d * d / (radius * radius);
            double weight = (radius - d) / radius * l[3];
            double total = 1 + weight;
            double x = (1 + outX * weight) / total, z = outZ * weight / total;
            double length = Math.sqrt(x * x + z * z);
            String what = "setting " + setting;
            assertEquals(2, wind.sources(), what + ": both reach it");
            assertEquals((4 + l[0] * falloff * weight) / total, wind.speed, 1e-4, what + ": speed");
            assertEquals((0.1f + l[1] * falloff * weight) / total, wind.minGustAmount, 1e-4, what + ": min gust");
            assertEquals((0.2f + l[2] * falloff * weight) / total, wind.maxGustAmount, 1e-4, what + ": max gust");
            assertEquals(x / length, wind.directionX, 1e-4, what + ": direction x");
            assertEquals(0, wind.directionY, 1e-6, what + ": direction y");
            assertEquals(z / length, wind.directionZ, 1e-4, what + ": direction z");
        }
    }

    @Test
    void askingAllocatesNothing() {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean ? bean : null;
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        WindSources winds = new WindSources(null);
        winds.add(source(0, 0, 0, new Quaternionf().rotateY(0.3f)));
        WindSourceComponent point = source(2, 1, 0, new Quaternionf());
        point.setWindType(WindSourceType.POINT);
        winds.add(point);
        winds.add(source(0, 5, 0, new Quaternionf().rotateX(0.2f)));
        WindSample wind = new WindSample();
        for (int i = 0; i < 2000; i++) {
            winds.windAt(i * 0.001, 1, 0, wind);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            winds.windAt(i * 0.001, 1, 0, wind);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 8_000, "a thousand questions allocated " + allocated + " bytes");
    }
}
