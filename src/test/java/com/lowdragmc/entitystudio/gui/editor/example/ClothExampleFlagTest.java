package com.lowdragmc.entitystudio.gui.editor.example;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBones;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The example's flag in its own breeze (doc 72 §4.8), as the cloth's solver runs it under Minecraft's gravity: blown,
 * it streams out along its breeze and goes on fluttering across it; in still air the same flag hangs folded down against
 * its pole. What {@code /es example cloth} promises, kept true when the flag's cloth or its breeze is retuned.
 */
class ClothExampleFlagTest {

    /** Minecraft's, blocks per second squared: what a body with no entity gravity of its own falls at. */
    private static final float GRAVITY = 32f;

    @Test
    void theFlagStreamsOutInItsBreezeAndFlutters() {
        Corner blown = blow(ClothExample.WIND_SPEED);
        Corner still = blow(0);
        System.out.printf(
                "[example flag] blown: corner x %.3f y %.3f, swinging %.3f across; still: x %.3f y %.3f%n",
                blown.x, blown.y, blown.swing, still.x, still.y);
        assertTrue(still.x < 0.6f && still.y < 1.2f, "in still air it hangs folded down against the pole: " + still);
        assertTrue(blown.x > 1.0f, "blown out along the breeze, its free corner far from the pole: " + blown);
        assertTrue(blown.y > still.y + 0.3f, "and held up: " + blown + " against " + still);
        assertTrue(blown.swing > 0.1f, "and fluttering across the flag while the breeze holds: " + blown);
    }

    private record Corner(float x, float y, float swing) {}

    /** Four seconds in a wind along the flag (+X) of {@code speed}; the free corner over the last two and a half. */
    private static Corner blow(float speed) {
        Mesh mesh = ClothExample.flagMesh("flag");
        ClothAsset asset = ClothExample.flagCloth("flag", mesh);
        ClothSimulation simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
        ClothBones bones = ClothBones.of(new String[] {ClothExample.POLE}, new Matrix4f[] {new Matrix4f()});
        Vector3f gravity = new Vector3f(0, -GRAVITY, 0), wind = new Vector3f(speed, 0, 0);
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
