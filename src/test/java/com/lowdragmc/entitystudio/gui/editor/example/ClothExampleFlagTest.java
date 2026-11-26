package com.lowdragmc.entitystudio.gui.editor.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBones;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The example's flag in its own breeze (doc 72 §4.8), as the cloth's solver runs it under Minecraft's gravity: blown,
 * it streams out along its breeze and goes on fluttering across it; in still air the same flag hangs folded down against
 * its pole. The breeze is the flag's alone: a point wind just upwind of it, reaching the flag and not a body standing a
 * few blocks off. What {@code /es example cloth} promises, kept true when the flag's cloth or its breeze is retuned.
 */
class ClothExampleFlagTest {

    /** Minecraft's, blocks per second squared: what a body with no entity gravity of its own falls at. */
    private static final float GRAVITY = 32f;

    private static final float EPS = 1e-4f;

    /**
     * Where the flag's cloth is blown — its renderer's object, at the flag's middle — the breeze is 6 blocks a second
     * along the flag: {@code 8 · (1 − (1.5 / 3)²)}, out from the source a block and a half upwind. Four blocks to either
     * side of the pole, and four behind it, where a body might stand, it reaches nothing.
     */
    @Test
    void theBreezeIsTheFlagsAlone() {
        ESObject breeze = ClothExample.breeze("flag");
        WindSourceComponent source = breeze.getComponent(WindSourceComponent.class);
        assertEquals(WindSourceType.POINT, source.windType(), "a point wind, not one blowing the whole level");
        Vector3f flag = ClothExample.flagMiddle(new Vector3f());
        assertEquals(0.85f, flag.x, EPS);
        assertEquals(2.4f, flag.y, EPS);

        Vector3f wind = windAt(breeze, flag);
        assertEquals(6f, wind.x, EPS, "along the flag at 6: " + wind);
        assertEquals(0f, wind.y, EPS);
        assertEquals(0f, wind.z, EPS);

        for (Vector3f body : new Vector3f[] {new Vector3f(-4, 0, 0), new Vector3f(4, 0, 0), new Vector3f(0, 0, 4)}) {
            WindSample there = sample(breeze, body);
            assertEquals(0, there.sources(), "nothing reaches " + body);
            assertEquals(0f, there.speed, 0f);
        }
    }

    @Test
    void theFlagStreamsOutInItsBreezeAndFlutters() {
        Vector3f breeze = windAt(ClothExample.breeze("flag"), ClothExample.flagMiddle(new Vector3f()));
        Corner blown = blow(breeze);
        Corner still = blow(new Vector3f());
        System.out.printf(
                "[example flag] breeze %s: corner x %.3f y %.3f, swinging %.3f across; still: x %.3f y %.3f%n",
                breeze, blown.x, blown.y, blown.swing, still.x, still.y);
        assertTrue(still.x < 0.6f && still.y < 1.2f, "in still air it hangs folded down against the pole: " + still);
        assertTrue(blown.x > 1.0f, "blown out along the breeze, its free corner far from the pole: " + blown);
        assertTrue(blown.y > still.y + 0.3f, "and held up: " + blown + " against " + still);
        assertTrue(blown.swing > 0.1f, "and fluttering across the flag while the breeze holds: " + blown);
    }

    /** What the breeze's source blows at {@code at}, both in the flag's tree. */
    private static WindSample sample(ESObject breeze, Vector3f at) {
        WindSourceComponent source = breeze.getComponent(WindSourceComponent.class);
        Vector3f from = breeze.transform().localPosition();
        WindSample wind = new WindSample().begin();
        wind.addPoint(
                at.x - from.x,
                at.y - from.y,
                at.z - from.z,
                source.strength(),
                source.speed(),
                source.minimumGustAmount(),
                source.maximumGustAmount(),
                source.radius());
        return wind.finish();
    }

    private static Vector3f windAt(ESObject breeze, Vector3f at) {
        return sample(breeze, at).velocity(new Vector3f());
    }

    private record Corner(float x, float y, float swing) {}

    /** Four seconds in {@code wind}; the free corner over the last two and a half. */
    private static Corner blow(Vector3f wind) {
        Mesh mesh = ClothExample.flagMesh("flag");
        ClothAsset asset = ClothExample.flagCloth("flag", mesh);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothBones bones = ClothBones.of(new String[] {ClothExample.POLE}, new Matrix4f[] {new Matrix4f()});
        Vector3f gravity = new Vector3f(0, -GRAVITY, 0);
        int corner = 3
                * GridSheet.vertex(
                        ClothExample.FLAG_COLUMNS, ClothExample.FLAG_ROWS - 1, ClothExample.FLAG_COLUMNS - 1);
        float sumX = 0, sumY = 0, minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        int samples = 0;
        for (int frame = 0; frame < 240; frame++) {
            simulation.prepare(1 / 60f, new Matrix4f(), 0, 0, 0, gravity, wind);
            simulation.simulate(bones);
            if (frame >= 90) {
                float[] x = simulation.positions();
                sumX += x[corner];
                sumY += x[corner + 1];
                minZ = Math.min(minZ, x[corner + 2]);
                maxZ = Math.max(maxZ, x[corner + 2]);
                samples++;
            }
        }
        return new Corner(sumX / samples, sumY / samples, maxZ - minZ);
    }
}
