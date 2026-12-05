package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.render.ClothDebugLines;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothColliders;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.cloth.ClothWeightedValue;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.animation.ESUpdateRate;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A renderer's cloth stepped by its pose source on a document tree (doc 72 §4.3). The world's half (a host, its jumps,
 * its gravity, a cloth for another mesh, a body nobody looked at) is {@code ClothGameTest}'s.
 */
class ClothStageTest {

    private static final float DT = 1 / 60f;
    private static final int COLUMNS = 5;
    private static final int ROWS = 6;

    private record Rig(AnimationComponent source, SkinnedMeshRendererComponent renderer, Mesh mesh) {

        ClothInstance cloth() {
            return renderer.clothInstance();
        }

        /** One frame; a cloth build it asked for is waited out, so the next frame starts the cloth, every run alike. */
        void frame() {
            source.updateFrame(DT);
            ClothBuilds.awaitIdle();
            source.evaluateFrame();
            source.afterFrame(DT);
        }

        void frames(int count) {
            for (int i = 0; i < count; i++) {
                frame();
            }
        }

        /** Frames until the cloth runs: the first asks for its build, the next starts it. */
        void start() {
            for (int i = 0; i < 5 && (cloth() == null || !cloth().hasResult()); i++) {
                frame();
            }
            assertTrue(cloth() != null && cloth().hasResult(), "the cloth started");
        }
    }

    /** Body a block up; a sheet sticking out backwards from it at its height, its first row held. */
    private static Rig rig(boolean clothForAnotherMesh) {
        return rig("mesh", clothForAnotherMesh ? "other_cloth" : "cloth");
    }

    /**
     * {@link #rig(boolean)} wearing any of the library's meshes and cloths: besides the sheet, a sheet drawn finer and
     * simulated on a coarse stand-in, and the same with its stand-in weighted to no bone.
     */
    private static Rig rig(String meshRef, String clothRef) {
        Skeleton skeleton = new Skeleton(new Joint[] {new Joint("Root", -1), new Joint("Body", 0)}, bind());
        Mesh mesh = sheet("mesh");
        Mesh other = sheet("other");
        Mesh standIn = standIn("stand_in", true);
        Mesh unskinned = standIn("unskinned_stand_in", false);
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "skeleton", skeleton)
                .put(ESAssetKinds.MESH, "mesh", mesh)
                .put(ESAssetKinds.MESH, "other", other)
                .put(ESAssetKinds.MESH, "stand_in", standIn)
                .put(ESAssetKinds.MESH, "unskinned_stand_in", unskinned)
                .put(ESAssetKinds.CLOTH, "cloth", pinnedFirstRow("mesh", mesh))
                .put(ESAssetKinds.CLOTH, "other_cloth", pinnedFirstRow("other", other))
                .put(ESAssetKinds.CLOTH, "stand_in_cloth", onStandIn("stand_in", standIn))
                .put(ESAssetKinds.CLOTH, "unskinned_stand_in_cloth", onStandIn("unskinned_stand_in", unskinned))
                .put(ESAssetKinds.CLOTH, "shaped_cloth", withShapes(pinnedFirstRow("mesh", mesh)))
                .put(ESAssetKinds.PHYSICS_ASSET, "shapes", shapes())
                .put(ESAssetKinds.CLOTH, "pinned_covered_cloth", with(pinnedFirstRow("mesh", mesh), "pinned_cover"))
                .put(ESAssetKinds.PHYSICS_ASSET, "pinned_cover", pinnedCover())
                .put(ESAssetKinds.CLOTH, "free_covered_cloth", with(pinnedFirstRow("mesh", mesh), "free_cover"))
                .put(ESAssetKinds.PHYSICS_ASSET, "free_cover", freeCover())
                .put(ESAssetKinds.CLIP, "sway", sway())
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
        renderer.setMeshName(meshRef);
        renderer.setBones(bones);
        renderer.setCloth(clothRef);
        AnimationComponent source = new AnimationComponent();
        root.addComponent(source);
        source.setSkeletonRef("skeleton");
        return new Rig(source, renderer, library.get(ESAssetKinds.MESH, meshRef));
    }

    /** The sheet drawn finer (submesh 0) over a coarse one it is simulated on (submesh 1). */
    private static Mesh standIn(String name, boolean skinned) {
        Matrix4f place = new Matrix4f().translation(0, 1, 0.2f).rotateX((float) Math.toRadians(-90));
        SubMesh fine = GridSheet.build(0, 2 * COLUMNS - 1, 2 * ROWS - 1, 0.5f, 0.6f, place, 1);
        SubMesh coarse = GridSheet.build(0, COLUMNS, ROWS, 0.5f, 0.6f, place, skinned ? 1 : -1);
        return new Mesh(
                name,
                new String[] {"Root", "Body"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -1, 0)},
                new SubMesh[] {fine, coarse});
    }

    private static ClothAsset onStandIn(String ref, Mesh mesh) {
        ClothAsset asset = ClothAsset.create(ref, mesh, 0, 1);
        float[] values = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < values.length; i++) {
            values[i] = i < COLUMNS ? 0 : 1;
        }
        return asset;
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
     * The hookup allocates nothing a frame, as the solver it runs does not ({@code ClothCostTest}): both halves of the
     * source's post-pose stages, and the CPU's blend. Allocation rather than time, for the reason
     * {@code AnimDynamicsCostTest} gives.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aFrameOfItAllocatesNothing(boolean posed) {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean ? bean : null;
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        // posed: the source's bones bound and a clip moving them, so the cloth's bones are read off the pose
        Rig rig = posed ? posedRig() : rig(false);
        rig.frames(5);
        assertTrue(rig.cloth().hasResult());
        if (posed) {
            assertNotNull(rig.source().modelPose(), "the source poses its bones");
        }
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
                "[cloth stage%s] %d particles: %d ns/frame, %d bytes/1000 frames%n",
                posed ? ", posed" : "", COLUMNS * ROWS, (System.nanoTime() - start) / 1000, allocated);
        // under one of the smallest objects a frame: a single vector a frame fails
        assertTrue(allocated < 8_000, "a thousand frames allocated " + allocated + " bytes");
    }

    /** {@link #rig} with the source's bones bound and a clip swaying the body to and fro. */
    private static Rig posedRig() {
        Rig rig = rig(false);
        ESObject root = rig.source().owner();
        ESObject rootBone = root.childObjects().get(0);
        ESObject[] bones = {rootBone, rootBone.childObjects().get(0)};
        rig.source().setRootBone(bones[0]);
        rig.source().setBones(bones);
        rig.source().setClipName("sway");
        return rig;
    }

    private static Clip sway() {
        Track move =
                new Track("Body", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 0.5f, 1f}, new float[] {
                    0f, 1f, 0f, 0.3f, 1f, 0f, 0f, 1f, 0f
                });
        return new Clip("sway", 1f, true, new Track[] {move}, Clip.NO_NOTIFIES, null);
    }

    /**
     * Switching the source off hands its bones back and the body stands in its reference pose: its cloth, left hanging
     * off the pose it last had, is drawn as skinned instead; switched back on — the body may be anywhere by then — the
     * cloth starts again from rest.
     */
    @Test
    void aSourceSwitchedOffTakesItsClothOffAndOnAgainItStartsAfresh() {
        Rig rig = rig(false);
        rig.frames(60);
        assertTrue(rig.cloth().hasResult());
        rig.source().setEnabled(false);
        assertFalse(rig.cloth().hasResult(), "nothing of the old pose is drawn");
        rig.source().setEnabled(true);
        rig.frame();
        assertTrue(rig.cloth().hasResult());
        assertEquals(
                ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                rig.cloth().simulation().lastTeleportMode());
    }

    /**
     * A body on the edge of the last size bracket its cloth simulates at, measured just in and just out by turns, does
     * not have its cloth taken off and put back from rest every other frame; well out for good, the cloth stops.
     */
    @Test
    void aBodyOnTheEdgeOfItsSizeBracketKeepsItsCloth() {
        Rig rig = rig(false);
        rig.renderer().setClothSizeThreshold(0);
        rig.frames(5);
        ESUpdateRate rate = rig.source().tree().updateRate();
        rate.advance(0, DT, true, 1f); // the first measurement is always a full frame
        for (int frame = 1; frame < 60; frame++) {
            // just over and just under the first bracket's edge (0.24, a squared screen radius)
            rate.advance(frame, DT, true, frame % 2 == 0 ? 0.25f : 0.23f);
            rig.frame();
            assertTrue(rig.cloth().hasResult(), "frame " + frame);
            assertNotEquals(
                    ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                    rig.cloth().simulation().lastTeleportMode(),
                    "frame " + frame);
        }
        for (int frame = 60; frame < 120; frame++) {
            rate.advance(frame, DT, true, 0.05f);
            rig.frame();
        }
        assertFalse(rig.cloth().hasResult(), "well out of the bracket for good, it stopped");
    }

    /** A gravity of the cloth's own, set on the renderer, replaces the world's: blown sideways, the free edge goes. */
    @Test
    void aGravityOverrideSetOnTheRendererMovesTheCloth() {
        Rig rig = rig(false);
        rig.start();
        rig.frames(60);
        int far = 3 * GridSheet.vertex(COLUMNS, ROWS - 1, 2);
        float before = rig.cloth().positions()[far];
        rig.renderer().clothInteractor().enableGravityOverride(new Vector3f(40, -5, 0));
        rig.frames(90);
        float after = rig.cloth().positions()[far];
        assertTrue(Math.abs(after - before) > 0.2f, "the free edge went sideways by " + (after - before));
    }

    /**
     * The renderer's mesh changed under a running cloth: until the cloth's next step it is not drawn on the new mesh
     * (its section is skinned as it is), nor blended into vertices skinned from it; then it is built again, or, made
     * for the old mesh, left off.
     */
    @Test
    void aClothIsNotDrawnOnAMeshItWasNotBuiltOn() {
        Rig rig = rig(false);
        rig.start();
        Mesh before = rig.mesh();
        assertTrue(rig.cloth().drawsOn(before));
        rig.renderer().setMeshName("stand_in");
        Mesh after = rig.renderer().mesh();
        assertNotSame(before, after);
        assertFalse(rig.cloth().drawsOn(after), "the old build is not drawn on the new mesh");
        float[] tooFew = {1, 2, 3};
        rig.cloth().blend(tooFew, new float[3]); // fewer vertices than it was built for: left alone, nothing thrown
        assertEquals(1f, tooFew[0]);
        rig.frames(3);
        assertFalse(rig.cloth().hasResult(), "a cloth made for the old mesh is left off the new one");
    }

    /**
     * A cloth simulated on a coarse stand-in: the stand-in is only simulated, not drawn; and one whose stand-in is
     * weighted to no bone is left off, as one whose drawn part is.
     */
    @Test
    void aStandInIsNotDrawnAndHasToBeSkinned() {
        Rig rig = rig("stand_in", "stand_in_cloth");
        rig.start();
        assertEquals(1, rig.cloth().hiddenSubmesh(rig.mesh()), "the stand-in is left out of the drawing");
        assertEquals(0, rig.cloth().renderSubmesh());
        rig.renderer().resolvedCloth().hideSimMesh = false;
        assertEquals(-1, rig.cloth().hiddenSubmesh(rig.mesh()), "unless the cloth says to draw it");

        Rig unskinned = rig("unskinned_stand_in", "unskinned_stand_in_cloth");
        unskinned.frames(4);
        assertFalse(unskinned.cloth().hasResult(), "a stand-in weighted to no bone is refused");
        assertNull(unskinned.cloth().build());
        assertEquals(-1, unskinned.cloth().hiddenSubmesh(unskinned.mesh()), "and, refused, hides nothing either");
    }

    /**
     * Two renderers wearing one cloth on one mesh share one build — and so one copy of its render mapping on the GPU —
     * made off the thread that asked; the cloth painted is built again, and shared again. A renderer whose body starts
     * out too small for its cloth never asks for one.
     */
    @Test
    void renderersWearingOneClothShareItsBuild() {
        Rig rig = rig(false);
        ESObject second = new ESObject("second");
        rig.source().owner().addChild(second);
        SkinnedMeshRendererComponent other = second.addComponent(new SkinnedMeshRendererComponent());
        other.setMeshName("mesh");
        other.setBones(rig.renderer().boneObjects());
        other.setCloth("cloth");
        rig.start();
        rig.frames(2);
        ClothBuild shared = rig.cloth().build();
        assertNotNull(shared);
        assertSame(shared, other.clothInstance().build(), "one build for both");

        rig.renderer().resolvedCloth().changed();
        rig.frames(3);
        assertNotSame(shared, rig.cloth().build(), "painted, it is built again");
        assertSame(rig.cloth().build(), other.clothInstance().build(), "and shared again");

        Rig far = rig(false);
        far.renderer().setClothSizeThreshold(0);
        far.source().tree().updateRate().advance(0, DT, true, 1f);
        far.source().tree().updateRate().advance(1, DT, true, 0.01f);
        far.frames(5);
        assertNull(far.cloth().build(), "too small from the start: nothing built");
        assertFalse(far.cloth().hasResult());
    }

    /**
     * A renderer read in sends the pose sources of its own tree looking for their stages again only when it wears a
     * cloth, or wore one: a body spawned with no cloth anywhere costs no source a walk of its tree.
     */
    @Test
    void readingInARendererSendsSourcesLookingOnlyWhereThereIsACloth() {
        Rig rig = rig(false);
        Rig elsewhere = rig(false);
        rig.frames(2);
        ESObject root = rig.source().owner();
        int before = root.postPoseEpoch();
        ESObject bareObject = new ESObject("bare");
        root.addChild(bareObject);
        SkinnedMeshRendererComponent bare = bareObject.addComponent(new SkinnedMeshRendererComponent());
        bare.setMeshName("mesh");
        bare.afterDeserialize();
        assertEquals(before, root.postPoseEpoch(), "no cloth: nothing to look for");
        elsewhere.renderer().afterDeserialize();
        assertEquals(before, root.postPoseEpoch(), "a cloth in another tree is that tree's business");
        rig.renderer().afterDeserialize();
        assertNotEquals(before, root.postPoseEpoch(), "this tree's cloth, read in again, is looked for again");
    }

    private static void stage(Rig rig, float[] positions, float[] normals) {
        rig.source().preparePostPose(DT);
        rig.source().runPostPose();
        rig.source().endPostPoseFrame();
        rig.cloth().blend(positions, normals);
    }

    /**
     * A sheet on a bone scaled to twice its size is drawn twice as big, and hangs twice as long: the lengths its shape
     * gives it are the mesh's in the same units the drawing rebuilds its surface by, the skin matrix of the bone it
     * hangs from, not only the host's scale. Its distances typed in blocks are the host's alone, as Unreal's are its
     * component's. Unscaled, the same sheet for comparison.
     */
    @ParameterizedTest
    @ValueSource(floats = {1f, 2f})
    void aClothOnAScaledBoneHangsAsLongAsItIsDrawn(float scale) {
        Rig rig = rig(false);
        ESObject body =
                rig.source().owner().childObjects().get(0).childObjects().get(0);
        body.transform().localScale(new Vector3f(scale));
        // free to hang its whole length: a block of Max Distance holds the far edge of a sheet sticking out that long
        // short of hanging straight down
        rig.renderer().clothInteractor().setMaxDistanceScale(3f);
        rig.start();
        rig.frames(180);
        ClothInstance cloth = rig.cloth();
        ClothSimulation simulation = cloth.simulation();
        assertEquals(scale, cloth.scale(), 1e-5f, "a mesh unit in the tree");
        assertEquals(scale, simulation.meshScale(), 1e-5f, "and in the simulation, which has no host here");
        assertEquals(1f, simulation.hostScale(), 1e-6f, "no host: a block is a block");
        assertEquals(simulation.config().collisionThickness, simulation.collisionThickness(), 1e-7f, "its thickness");
        for (int i = 0; i < simulation.particleCount(); i++) {
            if (!simulation.build().kinematic(i)) {
                assertEquals(
                        3f * simulation.config().maxDistance.high,
                        simulation.maxDistanceOf(i),
                        1e-6f,
                        "how far " + i + " may go");
            }
        }
        float[] rest = rig.mesh().submesh(0).positions();
        float[] at = cloth.positions();
        int top = 3 * GridSheet.vertex(COLUMNS, 0, 2), far = 3 * GridSheet.vertex(COLUMNS, ROWS - 1, 2);
        float drawn = scale * distance(rest, top, far);
        float hanging = distance(at, top, far);
        assertTrue(
                hanging > 0.97f * drawn && hanging < 1.1f * drawn,
                "hangs " + hanging + " from its pinned row, drawn " + drawn + " long");
    }

    /**
     * Where the drawing says what it drew (a client), a cloth whose renderer nothing draws — its material drawing nothing
     * there, its object hidden, its view leaving it out — is not simulated, and drawn again it starts from rest. Stopped
     * only once it has gone undrawn for a few frames and as long as its body's pose goes on unseen: a frame drawn without
     * it, a long one, or a moment off screen does not stop it; a body back from being away waits to be drawn. Asleep, it
     * keeps the box it is culled by where it last hung.
     */
    @Test
    void aClothNothingDrawsIsNotSimulatedAndDrawnAgainStartsFromRest() throws InterruptedException {
        ClothInstance.trackDraws(true);
        try {
            Rig rig = rig(false);
            rig.frames(10);
            assertFalse(rig.cloth().hasResult(), "never drawn: never simulated");
            assertFalse(rig.cloth().hasBounds(), "nor anywhere to be culled by");
            ClothSimulation built = rig.cloth().simulation();
            assertTrue(built == null || built.framesSimulated() == 0, "not one step");
            drawnFrames(rig, 30);
            assertTrue(rig.cloth().hasResult(), "drawn, it runs");

            Thread.sleep(300); // a hitch: still one frame
            rig.frame();
            assertTrue(rig.cloth().hasResult(), "a long frame, or one drawn without it, does not stop it");
            drawnFrames(rig, 2);

            int stepped = rig.cloth().simulation().framesSimulated();
            rig.frames(ClothInstance.UNDRAWN_FRAMES + 2);
            assertTrue(rig.cloth().hasResult(), "a few frames off screen, sooner than its body's pose stops: running");
            float[] hung = rig.cloth().bounds().clone();
            Thread.sleep(ESEntityRuntime.SEEN_WINDOW_NANOS / 1_000_000 + 50);
            rig.frame();
            assertFalse(rig.cloth().hasResult(), "and as long as its body's pose goes on unseen: stopped");
            assertEquals(
                    stepped + ClothInstance.UNDRAWN_FRAMES + 2,
                    rig.cloth().simulation().framesSimulated(),
                    "stepped no further than those frames");
            assertTrue(rig.cloth().hasBounds(), "asleep, culled by where it last hung");
            assertArrayEquals(hung, rig.cloth().bounds(), 0f);
            drawnFrames(rig, 1);
            assertTrue(rig.cloth().hasResult(), "drawn again, it runs again");
            assertEquals(
                    ClothSimulation.TeleportMode.TELEPORT_AND_RESET,
                    rig.cloth().simulation().lastTeleportMode(),
                    "from rest");

            drawnFrames(rig, 5);
            for (int i = 0; i < 5; i++) {
                rig.source().afterFrame(DT); // away: frames went by without the body
            }
            rig.frame();
            assertFalse(rig.cloth().hasResult(), "back from being away, it waits until it is drawn");
            drawnFrames(rig, 1);
            assertTrue(rig.cloth().hasResult(), "and then runs");
        } finally {
            ClothInstance.trackDraws(false);
        }
    }

    /** Frames in which the drawing drew the cloth: it says so after each, as a frame draws after its step. */
    private static void drawnFrames(Rig rig, int count) {
        for (int i = 0; i < count; i++) {
            rig.cloth().noteDrawn();
            rig.frame();
        }
    }

    private static float distance(float[] at, int a, int b) {
        return new Vector3f(at[a] - at[b], at[a + 1] - at[b + 1], at[a + 2] - at[b + 2]).length();
    }

    @Test
    void whatIsSetOnTheRendererReachesTheSimulation() {
        Rig rig = rig(false);
        rig.start();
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

    /**
     * Each of the interactor's settings, set to something none of them starts at, reaches the running simulation and is
     * set again on the one Recreate Clothing Actors makes: the anim drive's four, the material and the tethers as their
     * linear forms turn them ({@code clamp(ln(x) / ln(1000) + 1, 0, 1)}: 0.1 is ⅔, 0.01 is ⅓, 0.5 is 0.8997), the
     * velocity scales, the cloth's own gravity, collision with its self thickness, and the renderer's velocity scale.
     * Then Set Anim Drive Spring Stiffness, which replaces the anim drive with its linear form: the pull ⅔ where painted
     * full, none elsewhere, damping 0 to 1.
     */
    @Test
    void theInteractorsSettingsReachTheClothAndOutliveARecreate() {
        Rig rig = rig(false);
        rig.start();
        ClothInteractor controls = rig.renderer().clothInteractor();
        controls.setAnimDrive(0.2f, 0.7f, 0.3f, 0.9f);
        controls.setMaterialLinear(0.1f, 0.01f, 0.5f);
        controls.setLongRangeAttachmentLinear(0.1f, 1.2f);
        controls.setVelocityScale(new Vector3f(0.1f, 0.2f, 0.3f), 0.4f, 1.5f);
        controls.setGravity(0.5f, true, new Vector3f(1, -3, 2));
        controls.setCollision(0.03f, 0.4f, true, 0.05f);
        rig.renderer().setClothVelocityScale(0.6f);
        // ln(0.1) / ln(1000) = -1/3, ln(0.01) / ln(1000) = -2/3, ln(0.5) / ln(1000) = -0.1003433
        float twoThirds = 2 / 3f, oneThird = 1 / 3f, half = 0.8996567f;
        ClothSimulation before = null;
        for (int round = 0; round < 2; round++) {
            if (round == 1) {
                rig.renderer().recreateClothingActors();
            }
            rig.frame();
            ClothSimulation simulation = rig.cloth().simulation();
            String when = round == 0 ? "" : "recreated: ";
            if (round == 1) {
                assertNotSame(before, simulation, "a new simulation");
            }
            before = simulation;
            var config = simulation.config();
            assertWeighted(0.2f, 0.7f, config.animDriveStiffness, when + "the anim drive's pull");
            assertWeighted(0.3f, 0.9f, config.animDriveDamping, when + "its damping");
            assertWeighted(twoThirds, 1, config.edgeStiffness, when + "the edges, linear 0.1");
            assertWeighted(oneThird, 1, config.bendingStiffness, when + "the bending, linear 0.01");
            assertWeighted(half, 1, config.areaStiffness, when + "the area, linear 0.5");
            assertWeighted(twoThirds, 1, config.tetherStiffness, when + "the tethers, linear 0.1");
            assertWeighted(1.2f, 1.2f, config.tetherScale, when + "their scale, flat");
            assertEquals(new Vector3f(0.1f, 0.2f, 0.3f), config.linearVelocityScale, when + "the linear scales");
            assertEquals(0.4f, config.angularVelocityScale, when + "the angular one");
            assertEquals(1.5f, config.fictitiousAngularScale, when + "the fictitious one");
            assertEquals(0.5f, config.gravityScale, when + "the gravity scale");
            assertTrue(config.useGravityOverride, when + "its own gravity on");
            assertEquals(new Vector3f(1, -3, 2), config.gravity, when + "and what it is");
            assertEquals(0.03f, config.collisionThickness, when + "the collision thickness");
            assertEquals(0.4f, config.friction, when + "the friction");
            assertTrue(config.useCcd, when + "swept");
            assertEquals(0.05f, config.selfCollisionThickness, when + "the self collision thickness");
            assertEquals(0.6f, simulation.clothVelocityScale(), when + "the renderer's velocity scale");
        }

        controls.setAnimDriveSpringStiffness(0.1f);
        for (int round = 0; round < 2; round++) {
            if (round == 1) {
                rig.renderer().recreateClothingActors();
            }
            rig.frame();
            var config = rig.cloth().simulation().config();
            String when = round == 0 ? "the spring stiffness: " : "the spring stiffness, recreated: ";
            assertWeighted(0, twoThirds, config.animDriveStiffness, when + "pull");
            assertWeighted(0, 1, config.animDriveDamping, when + "damping");
        }
    }

    private static void assertWeighted(float low, float high, ClothWeightedValue value, String what) {
        assertEquals(low, value.low, 1e-5f, what + ": low");
        assertEquals(high, value.high, 1e-5f, what + ": high");
    }

    /**
     * What the interactor asks of the next frame, each in turn: Reset And Teleport's reset (with or without its
     * teleport, the reset wins), its teleport alone, neither; the interactor's own Teleport and Teleport And Reset; and
     * a teleport asked for and taken back by Reset Teleport Mode, which leaves an ordinary frame. Asked for once, each
     * is gone the frame after. Not across a recreate: a new simulation's first frame is from rest whatever was asked.
     */
    @Test
    void theInteractorsRequestsAreTheNextFramesAndOnlyIts() {
        Rig rig = rig(false);
        rig.start();
        rig.frames(5);
        ClothInteractor controls = rig.renderer().clothInteractor();
        ClothSimulation simulation = rig.cloth().simulation();
        ClothSimulation.TeleportMode none = ClothSimulation.TeleportMode.NONE,
                teleport = ClothSimulation.TeleportMode.TELEPORT,
                reset = ClothSimulation.TeleportMode.TELEPORT_AND_RESET;
        assertNextFrame(rig, simulation, () -> controls.resetAndTeleport(true, false), reset, "reset");
        assertNextFrame(rig, simulation, () -> controls.resetAndTeleport(true, true), reset, "both");
        assertNextFrame(rig, simulation, () -> controls.resetAndTeleport(false, true), teleport, "teleport");
        assertNextFrame(rig, simulation, () -> controls.resetAndTeleport(false, false), none, "neither");
        assertNextFrame(rig, simulation, controls::teleport, teleport, "Teleport");
        assertNextFrame(rig, simulation, controls::teleportAndReset, reset, "Teleport And Reset");
        assertNextFrame(
                rig,
                simulation,
                () -> {
                    controls.teleport();
                    assertEquals(
                            ClothSimulation.TeleportMode.TELEPORT,
                            controls.requestedTeleportMode(simulation),
                            "asked for");
                    controls.resetTeleportMode();
                    assertEquals(none, controls.requestedTeleportMode(simulation), "and taken back");
                },
                none,
                "taken back");
    }

    /**
     * The body's object set half a block along with Teleport — what a script's Set Position does with it on — makes the
     * next frame a teleport, and only it; set there without, the frame is an ordinary one: half a block is far under the
     * cloth's own teleport distance.
     */
    @Test
    void itsBodysObjectTeleportedTheNextFrameIsATeleport() {
        Rig rig = rig(false);
        rig.start();
        rig.frames(5);
        ClothSimulation simulation = rig.cloth().simulation();
        ESObject body = rig.source().owner();
        assertNextFrame(
                rig,
                simulation,
                () -> body.transform().setLocalPosition(new Vector3f(0.5f, 0f, 0f), false),
                ClothSimulation.TeleportMode.NONE,
                "moved");
        assertNextFrame(
                rig,
                simulation,
                () -> body.transform().setLocalPosition(new Vector3f(1f, 0f, 0f), true),
                ClothSimulation.TeleportMode.TELEPORT,
                "teleported");
    }

    private static void assertNextFrame(
            Rig rig, ClothSimulation simulation, Runnable ask, ClothSimulation.TeleportMode expected, String what) {
        ask.run();
        rig.frame();
        assertEquals(expected, simulation.lastTeleportMode(), what + ": the next frame");
        rig.frame();
        assertEquals(
                ClothSimulation.TeleportMode.NONE, simulation.lastTeleportMode(), what + ": and not the one after");
    }

    /**
     * Suspended, the renderer says so and the simulation is held — and still is on the simulation a recreate makes;
     * resumed, neither. One of two renderer and physics asset pairs taken away by Remove Cloth Collision Source leaves
     * the other's shape the only one the cloth meets, on this simulation and on a recreated one.
     */
    @Test
    void suspendingAndOneCollisionSourceRemovedOutliveARecreate() {
        Rig rig = rig(false);
        rig.start();
        SkinnedMeshRendererComponent renderer = rig.renderer();
        assertFalse(renderer.isClothingSimulationSuspended(), "running to start with");
        renderer.suspendClothingSimulation();
        assertTrue(renderer.isClothingSimulationSuspended(), "suspended, it says so");
        rig.frame();
        assertTrue(rig.cloth().simulation().isSuspended(), "the simulation is held");
        ClothSimulation held = rig.cloth().simulation();
        renderer.recreateClothingActors();
        rig.frame();
        assertNotSame(held, rig.cloth().simulation(), "recreated");
        assertTrue(rig.cloth().simulation().isSuspended(), "the new one held too");
        assertTrue(renderer.isClothingSimulationSuspended(), "and the renderer still says so");
        renderer.resumeClothingSimulation();
        assertFalse(renderer.isClothingSimulationSuspended(), "resumed, it says so");
        rig.frame();
        assertFalse(rig.cloth().simulation().isSuspended(), "the simulation runs");

        // another renderer on the same body carrying the shapes
        ESObject armourObject = new ESObject("armour");
        rig.source().owner().addChild(armourObject);
        SkinnedMeshRendererComponent armour = armourObject.addComponent(new SkinnedMeshRendererComponent());
        armour.setMeshName("mesh");
        armour.setBones(renderer.boneObjects());
        renderer.addClothCollisionSource(armour, "pinned_cover");
        renderer.addClothCollisionSource(armour, "free_cover");
        assertEquals(2, renderer.clothCollisionSourceCount(), "two pairs");
        rig.frame();
        assertEquals(2, rig.cloth().simulation().colliders().count(), "a capsule and a sphere met");
        renderer.removeClothCollisionSource(armour, "free_cover");
        assertEquals(1, renderer.clothCollisionSourceCount(), "one pair taken away, the other left");
        rig.frame();
        assertEquals(1, rig.cloth().simulation().colliders().count(), "only the capsule met");
        assertEquals(
                ClothColliders.Kind.CAPSULE,
                rig.cloth().simulation().colliders().kind(0),
                "the one left is the pair kept");
        renderer.recreateClothingActors();
        rig.frame();
        assertEquals(1, rig.cloth().simulation().colliders().count(), "recreated: still only the capsule");
    }

    /**
     * A wind of the cloth's own (Set Aerodynamics' Wind Velocity) is blown on top of the level's — in no level, all
     * there is: the hanging sheet is blown out along it, where the same sheet in still air hangs where it falls. Drag and
     * lift are set painted or not, Low and High alike.
     */
    @Test
    void theClothsOwnWindBlowsItOnTopOfTheLevels() {
        Rig blown = rig(false);
        Rig still = rig(false);
        blown.start();
        still.start();
        blown.renderer().clothInteractor().setAerodynamics(0.07f, 0.035f, new Vector3f(0, 0, 6));
        blown.frames(120);
        still.frames(120);
        ClothSimulation simulation = blown.cloth().simulation();
        assertEquals(new Vector3f(0, 0, 6), simulation.wind(), "in no level, the cloth's own is the wind");
        assertEquals(new Vector3f(), still.cloth().simulation().wind(), "and the other has none");
        assertEquals(0.07f, simulation.config().drag.low);
        assertEquals(0.07f, simulation.config().drag.high);
        assertEquals(0.035f, simulation.config().lift.low);
        assertEquals(0.035f, simulation.config().lift.high);
        float blownZ = meanZ(blown.cloth().positions()),
                stillZ = meanZ(still.cloth().positions());
        assertTrue(blownZ > stillZ + 0.05f, "blown out along +Z: " + blownZ + " against " + stillZ + " in still air");

        blown.renderer().clothInteractor().setAerodynamics(0.07f, 0.035f);
        blown.frame();
        assertEquals(new Vector3f(), simulation.wind(), "set again without one, it has none");
    }

    private static float meanZ(float[] at) {
        float sum = 0;
        for (int i = 2; i < at.length; i += 3) {
            sum += at[i];
        }
        return sum / (at.length / 3f);
    }

    /** A lines buffer that counts what it is given: vertices, and every one's coordinates summed. */
    private static final class CountingLines implements VertexConsumer {
        int vertices;
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            vertices++;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    /**
     * The debug views draw from what the step left, in the space they are carried into: the surface is every edge
     * once, two vertices a line; moved along +X by the matrix, every vertex moves with it; the colliders are drawn.
     */
    @Test
    void theDebugViewsDrawEveryEdgeOnceWhereTheyAreCarried() {
        Rig rig = rig("mesh", "shaped_cloth");
        rig.frames(30);
        ClothInstance cloth = rig.cloth();
        assertTrue(cloth.hasResult());
        ClothDebugLines drawing = new ClothDebugLines();
        CountingLines lines = new CountingLines();
        int surface = drawing.draw(lines, cloth, new Matrix4f(), ClothDebugLines.View.SIMULATION_MESH.bit());
        // a 5 × 6 grid of quads split once each: 6 rows of 4, 5 columns of 5, 20 diagonals — the pinned row's four,
        // which have no spring between them, among them
        assertEquals(6 * 4 + 5 * 5 + 20, surface, "every edge of the surface once");
        assertEquals(cloth.build().edgeCount() + 4, surface, "the springs' and the pinned row's");
        assertEquals(2 * surface, lines.vertices);

        CountingLines moved = new CountingLines();
        drawing.draw(moved, cloth, new Matrix4f().translation(10, 0, 0), ClothDebugLines.View.SIMULATION_MESH.bit());
        assertEquals(lines.minX + 10, moved.minX, 1e-4f, "carried by the matrix");
        assertEquals(lines.maxX + 10, moved.maxX, 1e-4f);

        CountingLines shapes = new CountingLines();
        int colliders = drawing.draw(shapes, cloth, new Matrix4f(), ClothDebugLines.View.COLLIDERS.bit());
        assertTrue(cloth.simulation().colliders().count() >= 4, "the physics asset's four shapes");
        assertTrue(colliders >= 4 * 24, "each drawn: " + colliders + " lines");
        // all four stand on Body, at x = 0: the sphere (0.1) and the box (0.1 a side) reach 0.1 either way
        assertEquals(-0.1f, shapes.minX, 1e-3f, "drawn as wide as they are");
        assertEquals(0.1f, shapes.maxX, 1e-3f);
        assertEquals(0, drawing.draw(new CountingLines(), cloth, new Matrix4f(), 0), "no view, nothing");
    }

    @Test
    void drawingEveryDebugViewAllocatesNothing() {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean ? bean : null;
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Rig rig = rig("mesh", "shaped_cloth");
        rig.frames(30);
        ClothInstance cloth = rig.cloth();
        cloth.simulation().setAerodynamics(0.035f, 0.035f, new Vector3f(1, 0, 2));
        rig.frame();
        ClothDebugLines drawing = new ClothDebugLines();
        CountingLines lines = new CountingLines();
        Matrix4f toCamera = new Matrix4f().translation(-3, -64, 2);
        int every = (1 << ClothDebugLines.View.values().length) - 1;
        for (int i = 0; i < 500; i++) {
            drawing.draw(lines, cloth, toCamera, every);
        }
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        int drawn = 0;
        for (int i = 0; i < 1000; i++) {
            drawn = drawing.draw(lines, cloth, toCamera, every);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            drawing.draw(lines, cloth, toCamera, every);
        }
        System.out.printf(
                "[cloth debug lines] every view, %d lines: %d ns/draw, %d bytes/1000 draws%n",
                drawn, (System.nanoTime() - start) / 1000, allocated);
        assertTrue(drawn > 100, "it drew: " + drawn);
        assertTrue(allocated < 8_000, "a thousand drawings allocated " + allocated + " bytes");
    }

    /** One body on Body: a sphere, a capsule, a box and a tapered capsule off the sheet's pinned row. */
    private static PhysicsAsset shapes() {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody body = new PhysicsBody();
        body.bone = "Body";
        body.shapes.add(PhysicsShape.sphere(0.1f));
        body.shapes.add(PhysicsShape.capsule(0.08f, 0.2f));
        body.shapes.add(PhysicsShape.box(0.1f, 0.2f, 0.05f));
        body.shapes.add(PhysicsShape.taperedCapsule(0.1f, 0.05f, 0.2f));
        asset.bodies.add(body);
        return asset;
    }

    private static ClothAsset withShapes(ClothAsset asset) {
        return with(asset, "shapes");
    }

    private static ClothAsset with(ClothAsset asset, String physicsAsset) {
        asset.physicsAsset = physicsAsset;
        return asset;
    }

    /**
     * A capsule along X round the pinned row alone: its axis 0.05 behind the row (which is at Body + (x, 0, 0.2)),
     * radius 0.08 — the row inside it, the next row 0.12 on, clear of it.
     */
    private static PhysicsAsset pinnedCover() {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody body = new PhysicsBody();
        body.bone = "Body";
        body.shapes.add(PhysicsShape.capsule(0.08f, 0.3f)
                .turned(new org.joml.Quaternionf().rotationZ((float) (Math.PI / 2)))
                .at(0, 0, 0.15f));
        asset.bodies.add(body);
        return asset;
    }

    /**
     * A sphere just under the middle of the sheet's free part, its top a little above the sheet: the points over it
     * start inside, are pushed up onto it, and the sheet falls and drapes over it.
     */
    private static PhysicsAsset freeCover() {
        PhysicsAsset asset = new PhysicsAsset();
        PhysicsBody body = new PhysicsBody();
        body.bone = "Body";
        body.shapes.add(PhysicsShape.sphere(0.2f).at(0, -0.15f, 0.5f));
        asset.bodies.add(body);
        return asset;
    }

    /** A lines buffer that counts its vertices by colour. */
    private static final class ColourLines implements VertexConsumer {
        final java.util.Map<Integer, Integer> byColour = new java.util.HashMap<>();

        int count(int argb) {
            return byColour.getOrDefault(argb, 0);
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            byColour.merge(alpha << 24 | red << 16 | green << 8 | blue, 1, Integer::sum);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    /**
     * The Colliders view turns a collider red only where the solver meets the cloth on it: a capsule round the pinned
     * row alone — points the animation holds, which the solver never pushes — keeps its own colour; a sphere the moving
     * part of the sheet is pushed onto goes red.
     */
    @Test
    void aColliderIsRedOnlyWhereAMovingPointMeetsIt() {
        Rig pinned = rig("mesh", "pinned_covered_cloth");
        pinned.start();
        pinned.frames(5);
        Rig free = rig("mesh", "free_covered_cloth");
        free.start();
        free.frames(5);
        ClothSimulation simulation = pinned.cloth().simulation();
        float[] x = simulation.positions();
        int middle = COLUMNS / 2;
        assertTrue(
                simulation.colliders().distance(0, x[3 * middle], x[3 * middle + 1], x[3 * middle + 2]) < 0,
                "a pinned point is inside the capsule");
        ClothDebugLines drawing = new ClothDebugLines();
        ColourLines pinnedLines = new ColourLines(), freeLines = new ColourLines();
        drawing.draw(pinnedLines, pinned.cloth(), new Matrix4f(), ClothDebugLines.View.COLLIDERS.bit());
        drawing.draw(freeLines, free.cloth(), new Matrix4f(), ClothDebugLines.View.COLLIDERS.bit());
        assertTrue(pinnedLines.count(ClothDebugLines.COLLIDER) > 0, "the capsule is drawn in its own colour");
        assertEquals(0, pinnedLines.count(ClothDebugLines.TOUCHED), "and not red: only pinned points are in it");
        assertTrue(freeLines.count(ClothDebugLines.TOUCHED) > 0, "the sphere the moving part lies on is red");
        assertEquals(0, freeLines.count(ClothDebugLines.COLLIDER), "all of it");
    }
}
