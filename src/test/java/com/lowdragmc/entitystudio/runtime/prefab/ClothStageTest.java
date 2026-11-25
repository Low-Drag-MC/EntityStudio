package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * A renderer's cloth stepped by its pose source on a document tree (doc 72 §4.3): the source finds it, works the frame
 * out, steps it after its pose, and leaves its particles in the tree's space for the drawing; the CPU's blend draws them;
 * a cloth for another mesh is left off; frames nobody saw start it again from rest; what is set on the renderer reaches
 * the simulation. The world's half (a host, its jumps, its gravity) is {@code ClothGameTest}'s.
 */
class ClothStageTest {

    private static final float DT = 1 / 60f;
    private static final int COLUMNS = 5;
    private static final int ROWS = 6;

    private record Rig(AnimationComponent source, SkinnedMeshRendererComponent renderer, Mesh mesh) {

        ClothInstance cloth() {
            return renderer.clothInstance();
        }

        void frame() {
            source.updateFrame(DT);
            source.evaluateFrame();
            source.afterFrame(DT);
        }

        void frames(int count) {
            for (int i = 0; i < count; i++) {
                frame();
            }
        }
    }

    /** Body a block up; a sheet sticking out backwards from it at its height, its first row held. */
    private static Rig rig(boolean clothForAnotherMesh) {
        Skeleton skeleton = new Skeleton(new Joint[] {new Joint("Root", -1), new Joint("Body", 0)}, bind());
        Mesh mesh = sheet("mesh");
        Mesh other = sheet("other");
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "skeleton", skeleton)
                .put(ESAssetKinds.MESH, "mesh", mesh)
                .put(ESAssetKinds.MESH, "other", other)
                .put(ESAssetKinds.CLOTH, "cloth", pinnedFirstRow("mesh", mesh))
                .put(ESAssetKinds.CLOTH, "other_cloth", pinnedFirstRow("other", other))
                .build();
        ESObject root = new ESObject("Root");
        PrefabInstance.in(library).adopt(root);
        ESObject[] bones = {new ESObject("Root"), new ESObject("Body")};
        root.addChild(bones[0]);
        bones[0].addChild(bones[1]);
        bones[1].transform().localPosition(new Vector3f(0, 1, 0));
        ESObject drawn = new ESObject("drawn");
        root.addChild(drawn);
        SkinnedMeshRendererComponent renderer = drawn.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName("mesh");
        renderer.setBones(bones);
        renderer.setCloth(clothForAnotherMesh ? "other_cloth" : "cloth");
        AnimationComponent source = new AnimationComponent();
        root.addComponent(source);
        source.setSkeletonRef("skeleton");
        return new Rig(source, renderer, mesh);
    }

    private static LocalPose bind() {
        LocalPose bind = new LocalPose(2);
        for (int i = 0; i < 2; i++) {
            bind.setRotation(i, 0f, 0f, 0f, 1f);
            bind.setScale(i, 1f, 1f, 1f);
        }
        bind.setTranslation(1, 0f, 1f, 0f);
        return bind;
    }

    private static Mesh sheet(String name) {
        Matrix4f place = new Matrix4f().translation(0, 1, 0.2f).rotateX((float) Math.toRadians(-90));
        SubMesh sheet = GridSheet.build(0, COLUMNS, ROWS, 0.5f, 0.6f, place, 1);
        return new Mesh(
                name,
                new String[] {"Root", "Body"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -1, 0)},
                new SubMesh[] {sheet});
    }

    private static ClothAsset pinnedFirstRow(String ref, Mesh mesh) {
        ClothAsset asset = ClothAsset.create(ref, mesh, 0, -1);
        float[] values = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < values.length; i++) {
            values[i] = i < COLUMNS ? 0 : 1;
        }
        return asset;
    }

    @Test
    void itsPoseSourceStepsItAndItFallsWhileItsFirstRowStays() {
        Rig rig = rig(false);
        rig.frames(60);
        ClothInstance cloth = rig.cloth();
        assertNotNull(cloth, "the source found the renderer's cloth");
        assertTrue(cloth.hasResult());
        float[] at = cloth.positions();
        float[] rest = rig.mesh().submesh(0).positions();
        int far = 3 * GridSheet.vertex(COLUMNS, ROWS - 1, 2);
        assertTrue(rest[far + 1] - at[far + 1] > 0.3f, "the free edge fell: " + (rest[far + 1] - at[far + 1]));
        for (int column = 0; column < COLUMNS; column++) {
            int i = 3 * column;
            assertEquals(rest[i], at[i], 1e-5f);
            assertEquals(rest[i + 1], at[i + 1], 1e-5f);
            assertEquals(rest[i + 2], at[i + 2], 1e-5f);
        }
        float[] box = cloth.bounds();
        assertTrue(box[1] <= at[far + 1] && box[4] >= rest[1], "the bounds hold the particles");
    }

    @Test
    void theCpuBlendDrawsTheParticlesByTheBlendWeight() {
        Rig rig = rig(false);
        rig.frames(60);
        ClothInstance cloth = rig.cloth();
        SubMesh sheet = rig.mesh().submesh(0);
        float[] positions = sheet.positions().clone();
        float[] normals = sheet.normals().clone();
        cloth.blend(positions, normals);
        float[] at = cloth.positions();
        for (int i = 0; i < positions.length; i++) {
            assertEquals(at[i], positions[i], 1e-4f, "every drawn vertex on its particle: " + i);
        }
        for (int v = 0; v < sheet.vertexCount(); v++) {
            float length = new Vector3f(normals[3 * v], normals[3 * v + 1], normals[3 * v + 2]).length();
            assertEquals(1f, length, 1e-4f, "unit normals");
        }

        rig.renderer().setClothBlendWeight(0.5f);
        int version = cloth.version();
        rig.frame();
        assertTrue(cloth.version() != version, "a new blend weight is something new to draw");
        float[] half = sheet.positions().clone();
        cloth.blend(half, sheet.normals().clone());
        float[] rest = sheet.positions();
        at = cloth.positions();
        int far = 3 * GridSheet.vertex(COLUMNS, ROWS - 1, 2);
        assertEquals((rest[far + 1] + at[far + 1]) / 2, half[far + 1], 1e-4f, "halfway at half the weight");
    }

    /**
     * The hookup allocates nothing a frame, as the solver it runs does not ({@code ClothCostTest}): the source's two
     * halves of its post-pose stages — the frame worked out, the cloth prepared, its bones read, stepped, left in the
     * tree's space — and the CPU's blend. Allocation rather than time, for the reason {@code AnimDynamicsCostTest}
     * gives.
     */
    @Test
    void aFrameOfItAllocatesNothing() {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean ? bean : null;
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Rig rig = rig(false);
        SubMesh sheet = rig.mesh().submesh(0);
        float[] positions = sheet.positions().clone();
        float[] normals = sheet.normals().clone();
        for (int i = 0; i < 500; i++) {
            stage(rig, positions, normals);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            stage(rig, positions, normals);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            stage(rig, positions, normals);
        }
        System.out.printf(
                "[cloth stage] %d particles: %d ns/frame, %d bytes/1000 frames%n",
                COLUMNS * ROWS, (System.nanoTime() - start) / 1000, allocated);
        assertTrue(allocated < 64_000, "a thousand frames allocated " + allocated + " bytes");
    }

    private static void stage(Rig rig, float[] positions, float[] normals) {
        rig.source().preparePostPose(DT);
        rig.source().runPostPose();
        rig.source().endPostPoseFrame();
        rig.cloth().blend(positions, normals);
    }

    @Test
    void aClothMadeForAnotherMeshIsLeftOff() {
        Rig rig = rig(true);
        rig.frames(5);
        assertFalse(rig.cloth() != null && rig.cloth().hasResult());
    }

    @Test
    void framesNobodySawStartItAgainFromRest() {
        Rig rig = rig(false);
        rig.frames(60);
        assertEquals(ClothSimulation.TeleportMode.NONE, rig.cloth().simulation().lastTeleportMode());
        for (int i = 0; i < 5; i++) {
            rig.source().afterFrame(DT);
        }
        rig.frame();
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                rig.cloth().simulation().lastTeleportMode());
    }

    @Test
    void whatIsSetOnTheRendererReachesTheSimulation() {
        Rig rig = rig(false);
        rig.renderer().setClothMaxDistanceScale(0.5f);
        rig.renderer().clothInteractor().setDamping(0.2f, 0.1f);
        rig.renderer().clothInteractor().setCollision(0.05f, 0.3f, true);
        rig.frame();
        ClothSimulation simulation = rig.cloth().simulation();
        assertEquals(0.5f, simulation.maxDistanceScale());
        assertEquals(0.2f, simulation.config().damping);
        assertEquals(0.1f, simulation.config().localDamping);
        assertEquals(0.05f, simulation.config().collisionThickness);
        assertTrue(simulation.config().useCcd);

        rig.renderer().suspendClothingSimulation();
        rig.frame();
        assertTrue(simulation.isSuspended());
        rig.renderer().resumeClothingSimulation();
        rig.frame();
        assertFalse(simulation.isSuspended());
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT,
                simulation.lastTeleportMode(),
                "resumed, it is carried over rather than thrown");

        rig.renderer().forceClothNextUpdateTeleportAndReset();
        rig.frame();
        assertEquals(ClothSimulation.TeleportMode.TELEPORT_AND_RESET, simulation.lastTeleportMode());
    }
}
