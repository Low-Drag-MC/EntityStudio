package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import org.junit.jupiter.api.Test;

/**
 * Block boxes as the solver takes them: a sheet dropped on a floor rests on it, the floor's box grown by UE's 2 cm and
 * the cloth's own thickness; the same floor stays where it is in the level while the body walks over it; and the boxes
 * are where {@link ClothSimulation#blockReach} says to look.
 */
class ClothBlockCollisionTest {

    private static final float FRAME = 1 / 60f;

    /** A one-block sheet half a block over the floor, free to fall, its edges and bending on. */
    private static ClothSimulation sheet() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(7, 7, 1, 1, true, 0.5f));
        ClothAsset asset = ClothFixtures.allFree(mesh, 50);
        asset.config.damping = 0.1f;
        return new ClothSimulation(ClothBuild.of(asset, mesh, null));
    }

    /** The floor: the top of the blocks at y = 0, four blocks across, as the gatherer hands it over, origin taken off. */
    private static void floor(ClothSimulation simulation, double originX, double originY, double originZ) {
        simulation.blocks().clear();
        simulation
                .blocks()
                .add(
                        (float) (-2 - originX),
                        (float) (-1 - originY),
                        (float) (-2 - originZ),
                        (float) (2 - originX),
                        (float) (0 - originY),
                        (float) (2 - originZ));
    }

    @Test
    void aSheetDroppedOnTheFloorRestsOnIt() {
        ClothSimulation on = sheet();
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        for (int frame = 0; frame < 120; frame++) {
            on.prepare(FRAME, rig.modelToSim, 0, 0, 0, rig.gravity, rig.wind);
            floor(on, 0, 0, 0);
            on.simulate(rig.bones);
        }
        float rest = ClothBlockBoxes.THICKNESS + on.collisionThickness();
        float lowest = lowest(on.positions());
        assertEquals(rest, lowest, 2e-3f, "on the floor, UE's 2 cm and its own 1 cm off it");
        // lying 3 cm over the floor's top, it still looks far enough down to find the block it lies on
        double[] region = new double[6];
        on.prepare(FRAME, rig.modelToSim, 0, 0, 0, rig.gravity, rig.wind);
        assertTrue(on.blockReach(FRAME, region));
        assertTrue(region[1] < 0, "the region reaches the floor's top: " + region[1]);

        ClothSimulation off = sheet();
        for (int frame = 0; frame < 120; frame++) {
            rig.step(off, FRAME);
        }
        assertTrue(lowest(off.positions()) < -1, "without the floor it falls: " + lowest(off.positions()));
    }

    /** The body walks along X over the floor; the floor stays put in the level, the cloth lands on it all the same. */
    @Test
    void theFloorStaysInTheLevelWhileTheBodyMoves() {
        ClothSimulation simulation = sheet();
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        double originX = 0;
        for (int frame = 0; frame < 120; frame++) {
            originX += 0.01;
            simulation.prepare(FRAME, rig.modelToSim, originX, 0, 0, rig.gravity, rig.wind);
            floor(simulation, originX, 0, 0);
            simulation.simulate(rig.bones);
            for (int c = 0; c < simulation.colliders().count(); c++) {
                assertTrue(simulation.colliders().still(c));
            }
        }
        float rest = ClothBlockBoxes.THICKNESS + simulation.collisionThickness();
        assertEquals(rest, lowest(simulation.positions()), 2e-3f);
    }

    /**
     * The reference bone turns a degree a frame and the cloth is carried with all of it (no share felt as inertia, no
     * spin force): resting on the floor, it turns exactly with the bone and stays at its rest height. The floor is a
     * block, fixed in the level: carried with the bone it would spin under the cloth each frame and drag it back by its
     * friction.
     */
    @Test
    void aFloorStaysPutWhileTheReferenceBoneTurns() {
        ClothSimulation simulation = sheet();
        simulation.config().angularVelocityScale = 0;
        simulation.config().linearVelocityScale.set(0);
        simulation.config().fictitiousAngularScale = 0;
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        float[] rest = ClothFixtures.sheet(7, 7, 1, 1, true, 0.5f).positions();
        float degrees = 0;
        for (int frame = 0; frame < 120; frame++) {
            degrees = frame;
            rig.root.rotationY((float) Math.toRadians(degrees));
            simulation.prepare(FRAME, rig.modelToSim, 0, 0, 0, rig.gravity, rig.wind);
            floor(simulation, 0, 0, 0);
            simulation.simulate(rig.bones);
        }
        float[] x = simulation.positions();
        org.joml.Vector3f inBone = new org.joml.Vector3f();
        float worst = 0;
        for (int i = 0; i < x.length / 3; i++) {
            // back into the bone's frame: where it lay in the mesh, on X and Z
            rig.root.invert(new org.joml.Matrix4f()).transformPosition(x[3 * i], x[3 * i + 1], x[3 * i + 2], inBone);
            worst = Math.max(worst, Math.max(Math.abs(inBone.x - rest[3 * i]), Math.abs(inBone.z - rest[3 * i + 2])));
        }
        assertTrue(worst < 5e-3f, "turned with the bone, " + degrees + " degrees: off by " + worst);
        float restHeight = ClothBlockBoxes.THICKNESS + simulation.collisionThickness();
        assertEquals(restHeight, lowest(x), 2e-3f, "and resting on the floor");
    }

    /**
     * Where to look: last step's particles in the level, both where they were and moved as the origin since, padded by
     * UE's 2 cm and by how far a cloth stands off a block (the box's 2 cm and its own 1 cm), so a cloth lying on a block
     * still finds it.
     */
    @Test
    void theReachIsLastStepsBoundsPaddedAndMoved() {
        ClothSimulation simulation = sheet();
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        double[] region = new double[6];
        simulation.prepare(FRAME, rig.modelToSim, 10, 20, 30, rig.gravity, rig.wind);
        assertTrue(!simulation.blockReach(FRAME, region), "nothing before the first step");
        simulation.simulate(rig.bones);
        // the next frame's origin half a block further along X
        simulation.prepare(FRAME, rig.modelToSim, 10.5, 20, 30, rig.gravity, rig.wind);
        assertTrue(simulation.blockReach(FRAME, region));
        float pad = 0.02f + 0.02f + 0.01f;
        assertEquals(10 - 0.5 - pad, region[0], 1e-5);
        assertEquals(20 + 0.5 - pad, region[1], 1e-5);
        assertEquals(30 - pad, region[2], 1e-5);
        assertEquals(10 + 0.5 + 0.5 + pad, region[3], 1e-5);
        assertEquals(20 + 0.5 + pad, region[4], 1e-5);
        assertEquals(30 + 1 + pad, region[5], 1e-5);
    }

    private static float lowest(float[] x) {
        float lowest = Float.MAX_VALUE;
        for (int i = 1; i < x.length; i += 3) {
            lowest = Math.min(lowest, x[i]);
        }
        return lowest;
    }
}
