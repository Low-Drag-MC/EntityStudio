package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A cloth simulated on a stand-in part of its mesh has the stand-in left out of the drawing whether or not the cloth
 * runs: held still by Disable Cloth Simulation from the start, so never built, and on a renderer no pose source drives,
 * so never stepped. Not once the cloth is left off the mesh (made for another), and never for a cloth simulated on the
 * part it is drawn on.
 */
class ClothStandInTest {

    private static final float DT = 1 / 60f;
    private static final int COLUMNS = 5;
    private static final int ROWS = 6;
    /** The coarse part the cloth is simulated on, under the fine one it is drawn on */
    private static final int STAND_IN = 1;

    private record Rig(@Nullable AnimationComponent source, SkinnedMeshRendererComponent renderer, Mesh mesh) {

        void frames(int count) {
            for (int i = 0; i < count; i++) {
                source.updateFrame(DT);
                ClothBuilds.awaitIdle();
                source.evaluateFrame();
                source.afterFrame(DT);
            }
        }

        int hidden() {
            return renderer.hiddenClothSubmesh(mesh);
        }
    }

    @Test
    void aStandInIsLeftOutWhileTheClothIsHeldStillFromTheStart() {
        Rig rig = rig("stand_in", "stand_in_cloth", true, true);
        rig.frames(5);
        assertNotNull(rig.renderer().clothInstance(), "its pose source runs it");
        assertFalse(rig.renderer().clothInstance().hasResult(), "held still: nothing simulated");
        assertNull(rig.renderer().clothInstance().build(), "nor built");
        assertEquals(STAND_IN, rig.hidden(), "the stand-in is left out all the same");

        rig.renderer().setDisableClothSimulation(false);
        rig.frames(5);
        assertTrue(rig.renderer().clothInstance().hasResult(), "let go, it runs");
        assertEquals(STAND_IN, rig.hidden(), "and the stand-in stays out");
    }

    @Test
    void aStandInIsLeftOutWithNoPoseSourceToRunIt() {
        Rig rig = rig("stand_in", "stand_in_cloth", false, false);
        assertNull(rig.renderer().clothInstance(), "nothing runs it");
        assertEquals(STAND_IN, rig.hidden(), "the stand-in is left out all the same");
    }

    @Test
    void aClothLeftOffTheMeshLeavesEveryPartDrawn() {
        Rig posed = rig("stand_in", "other_stand_in_cloth", true, false);
        posed.frames(5);
        assertFalse(posed.renderer().clothInstance().hasResult(), "made for another mesh, it is left off");
        assertEquals(-1, posed.hidden(), "so its stand-in, part 1 there, hides nothing here");
        Rig unposed = rig("stand_in", "other_stand_in_cloth", false, false);
        assertEquals(-1, unposed.hidden(), "nor with nothing to run it");
        Rig running = rig("other_stand_in", "other_stand_in_cloth", true, false);
        running.frames(5);
        assertEquals(STAND_IN, running.hidden(), "on its own mesh it hides its stand-in, which is part 1");
    }

    @Test
    void aClothSimulatedWhereItIsDrawnHidesNothing() {
        Rig rig = rig("stand_in", "drawn_part_cloth", true, false);
        rig.frames(5);
        assertTrue(rig.renderer().clothInstance().hasResult(), "it runs");
        assertEquals(-1, rig.hidden());
        assertEquals(-1, rig("stand_in", "", false, false).hidden(), "and a renderer wearing none hides nothing");
    }

    private static Rig rig(String meshRef, String clothRef, boolean posed, boolean heldStill) {
        Skeleton skeleton = new Skeleton(new Joint[] {new Joint("Root", -1), new Joint("Body", 0)}, bind());
        Mesh standIn = standIn("stand_in");
        Mesh other = standIn("other_stand_in");
        ClothAsset drawnPart = ClothAsset.create("stand_in", standIn, 0, -1);
        pinFirstRow(drawnPart, 2 * COLUMNS - 1);
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.SKELETON, "skeleton", skeleton)
                .put(ESAssetKinds.MESH, "stand_in", standIn)
                .put(ESAssetKinds.MESH, "other_stand_in", other)
                .put(ESAssetKinds.CLOTH, "stand_in_cloth", onStandIn("stand_in", standIn))
                .put(ESAssetKinds.CLOTH, "other_stand_in_cloth", onStandIn("other_stand_in", other))
                .put(ESAssetKinds.CLOTH, "drawn_part_cloth", drawnPart)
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
        renderer.setDisableClothSimulation(heldStill);
        renderer.setCloth(clothRef);
        AnimationComponent source = null;
        if (posed) {
            source = new AnimationComponent();
            root.addComponent(source);
            source.setSkeletonRef("skeleton");
        }
        return new Rig(source, renderer, library.get(ESAssetKinds.MESH, meshRef));
    }

    /** A sheet drawn finer (part 0) over a coarse one it is simulated on (part 1), both on the Body bone. */
    private static Mesh standIn(String name) {
        Matrix4f place = new Matrix4f().translation(0, 1, 0.2f).rotateX((float) Math.toRadians(-90));
        SubMesh fine = GridSheet.build(0, 2 * COLUMNS - 1, 2 * ROWS - 1, 0.5f, 0.6f, place, 1);
        SubMesh coarse = GridSheet.build(0, COLUMNS, ROWS, 0.5f, 0.6f, place, 1);
        return new Mesh(
                name,
                new String[] {"Root", "Body"},
                new Matrix4f[] {new Matrix4f(), new Matrix4f().translation(0, -1, 0)},
                new SubMesh[] {fine, coarse});
    }

    private static ClothAsset onStandIn(String ref, Mesh mesh) {
        ClothAsset asset = ClothAsset.create(ref, mesh, 0, STAND_IN);
        assertTrue(asset.hideSimMesh, "a stand-in is hidden as it comes");
        pinFirstRow(asset, COLUMNS);
        return asset;
    }

    private static void pinFirstRow(ClothAsset asset, int columns) {
        float[] values = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        for (int i = 0; i < values.length; i++) {
            values[i] = i < columns ? 0 : 1;
        }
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
}
