package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.LevelPhysicsScene;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PhysBodyOp;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * Hide Bone By Name's physics option on a body in the level (doc 76 §10.7): Terminate takes the bodies at and under the
 * bone, from the pose source driving the mesh; None leaves them. Hiding itself is drawing only (HiddenBonesTest).
 */
@GameTestHolder(EntityStudio.MODID)
public final class HideBoneGameTest {

    private static final String BATCH = "es_hide_bone";
    private static final String STILL = "estest:hide_bone_still";
    private static final String HUMANOID = "estest:hide_bone_humanoid";

    private HideBoneGameTest() {}

    /** The block humanoid: a bone object per joint, its mesh skinned to them, a pose source with its bodies. */
    private static ESObject humanoid(PhysicsTestModels.Model model) {
        ESObject root = new ESObject("Humanoid");
        Skeleton rig = model.skeleton();
        LocalPose bind = new LocalPose(rig.jointCount());
        rig.copyBindPoseTo(bind);
        ESObject[] bones = new ESObject[rig.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = new ESObject(rig.joint(i).name());
            bones[i].transform().localPosition(bind.getTranslation(i, new Vector3f()));
            int parent = rig.joint(i).parent();
            (parent < 0 ? root : bones[parent]).addChild(bones[i]);
        }
        ESObject drawn = new ESObject("drawn");
        root.addChild(drawn);
        SkinnedMeshRendererComponent mesh = drawn.addComponent(new SkinnedMeshRendererComponent());
        mesh.setMeshName(HUMANOID);
        mesh.setRootBone(bones[0]);
        mesh.setBones(bones);
        AnimationComponent source = new AnimationComponent();
        source.setClip(AssetRef.of(STILL));
        source.setSkeleton(AssetRef.of(HUMANOID));
        source.setPhysicsAssetRef(AssetRef.of(HUMANOID));
        source.setRootBone(bones[0]);
        source.setBones(bones);
        root.addComponent(source);
        return root;
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 80)
    @PrefixGameTestTemplate(false)
    public static void terminateTakesTheBodiesUnderTheHiddenBoneAndNoneLeavesThem(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable() || LevelPhysicsScene.of(helper.getLevel()) == null) {
            helper.fail("no level physics: MineBox3D did not load");
            return;
        }
        PhysicsTestModels.Model model = PhysicsTestModels.blockHumanoid();
        PhysicsAsset asset = PoseSourcePhysicsGameTest.assetOf(model);
        ESAssets library = ESAssets.builder()
                .source(AssetSource.of(
                        ESAssetKinds.CLIP,
                        ref -> STILL.equals(ref) ? ESGameTestHelpers.constX(STILL, "root", 0f, 1f, true) : null))
                .source(AssetSource.of(ESAssetKinds.SKELETON, ref -> HUMANOID.equals(ref) ? model.skeleton() : null))
                .source(AssetSource.of(ESAssetKinds.PHYSICS_ASSET, ref -> HUMANOID.equals(ref) ? asset : null))
                .source(AssetSource.of(ESAssetKinds.MESH, ref -> HUMANOID.equals(ref) ? model.mesh() : null))
                .build();
        StudioEntity holder = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 3));
        MoverPrefabs.giveBody(holder, ESMountFlags.CONTROL_ONLY, library, () -> humanoid(model));
        ESObject root = ESEntityRuntime.instance(holder, MoverPrefabs.MOUNT).root();
        AnimationComponent source = root.getComponent(AnimationComponent.class);
        // a server poses nothing of its own (doc 56 §20): given a pose as a script's Play gives it
        source.play();
        helper.runAfterDelay(10, () -> {
            PoseSourcePhysics physics = source.physicsInLevel();
            SkinnedMeshRendererComponent mesh =
                    root.findAllByName("drawn").getFirst().getComponent(SkinnedMeshRendererComponent.class);
            assertTrue(
                    helper,
                    "the humanoid has its bodies",
                    physics != null && physics.bodyOfBone("rightArm") != null && physics.bodyOfBone("leftArm") != null);

            mesh.hideBoneByName("leftArm", PhysBodyOp.NONE);
            assertTrue(helper, "None: the left arm is hidden", mesh.isBoneHiddenByName("leftArm"));
            assertTrue(helper, "and keeps its body", physics.bodyOfBone("leftArm") != null);

            mesh.hideBoneByName("rightArm", PhysBodyOp.TERM);
            assertTrue(helper, "Terminate: the right arm's body is gone", physics.bodyOfBone("rightArm") == null);
            assertTrue(
                    helper,
                    "and no other",
                    physics.bodyOfBone("leftArm") != null
                            && physics.bodyOfBone("head") != null
                            && physics.bodyOfBone("body") != null);

            mesh.unHideBoneByName("rightArm");
            assertTrue(
                    helper,
                    "shown again, it stays gone",
                    !mesh.isBoneHiddenByName("rightArm") && physics.bodyOfBone("rightArm") == null);
            helper.succeed();
        });
    }
}
