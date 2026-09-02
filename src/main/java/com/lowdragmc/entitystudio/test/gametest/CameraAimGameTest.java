package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>Who decides where a follow camera points.</b>
 *
 * <p>Unreal splits this into a switch and three axes — {@code bUsePawnControlRotation}, then
 * {@code bInheritYaw/Pitch/Roll} ({@code SpringArmComponent.cpp:54-90}) — and the whole point of
 * having both is that a camera can follow on one axis and not on another. Before they existed, the
 * object's rotation did <b>nothing at all</b>: an author could turn it in the editor and see no
 * change anywhere, which reads as a broken transform rather than as a camera that is not steered
 * that way.
 *
 * <p>⚠️ <b>A gametest rather than a unit test</b>, because the answer is composed: the object's
 * rotation is relative to a prefab tree, which is drawn against a half turn, on a body that has its
 * own orientation. A test that handed {@code aimedRotation} a bare quaternion would be checking the
 * three lines of arithmetic and none of the composition — and the composition is the part that has
 * a body in it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CameraAimGameTest {

    private CameraAimGameTest() {
    }

    /** Where the player is looking, in this test: a yaw and a pitch nothing else uses. */
    private static final float VIEW_YAW = 40f;
    private static final float VIEW_PITCH = -15f;

    /** What the object is turned to, distinct from the view on every axis. */
    private static final float OBJECT_YAW = -110f;

    /**
     * A camera on an object turned to {@code OBJECT_YAW}, mounted on a pig facing north.
     *
     * <p>⚠️ The pig's own facing is zeroed so the assertions can name absolute angles. That the
     * body's orientation is folded in at all is covered by the last test here.
     */
    private static FollowCameraComponent mounted(GameTestHelper helper, float objectYaw) {
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        pig.setYRot(0f);
        pig.yBodyRot = 0f;
        pig.yBodyRotO = 0f;

        ESObject root = new ESObject("CameraRig");
        ESObject carrier = new ESObject("Camera");
        carrier.transform().localRotation(
                com.lowdragmc.entitystudio.core.movement.Orientation.toQuaternion(
                        objectYaw, 0f, 0f, new Quaternionf()));
        FollowCameraComponent camera = new FollowCameraComponent();
        carrier.addComponent(camera);
        root.addChild(carrier);

        var instance = PrefabInstance.in(ESGameTestHelpers.oneTree(root)).host(pig)
                .instantiate(ResourceLocation.parse("estest:camera_rig"));
        assertTrue(helper, "the tree was built", instance != null);
        // ⚠️⚠️ From the INSTANCE, not the template. `instantiate` deep-copies, so the component
        // built above is on an object nothing owns — its tree() is null, `ownRotation` bails out
        // with zeroes, and the assertions here pass by looking at a camera the game never sees.
        // Three of the four tests below were green that way until the fourth one was not.
        FollowCameraComponent mounted =
                instance.root().getComponentInChildren(FollowCameraComponent.class);
        assertTrue(helper, "the instantiated tree carries the camera", mounted != null);
        return mounted;
    }

    /** ⭐ The default: a follow camera looks where the player looks, and the object is ignored. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void followingTakesTheView(GameTestHelper helper) {
        FollowCameraComponent camera = mounted(helper, OBJECT_YAW);

        Vector3f aimed = camera.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertEq(helper, "yaw is the view's", VIEW_YAW, aimed.x, 0.01f);
        assertEq(helper, "pitch is the view's", VIEW_PITCH, aimed.y, 0.01f);
        helper.succeed();
    }

    /**
     * ⭐⭐ The switch: off, and the camera points where its object points.
     *
     * <p>This is the fixed camera — a shot in a cutscene, a security camera, a level with a set
     * angle. Without it, the only camera expressible was one welded to the player's mouse.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void notFollowingTakesTheObject(GameTestHelper helper) {
        FollowCameraComponent camera = mounted(helper, OBJECT_YAW);
        camera.followViewRotation = false;

        Vector3f aimed = camera.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertTrue(helper, "the view is not what came back: " + aimed.x,
                Math.abs(net.minecraft.util.Mth.wrapDegrees(aimed.x - VIEW_YAW)) > 1f);
        assertEq(helper, "pitch comes from the object, which is level", 0f, aimed.y, 0.01f);
        helper.succeed();
    }

    /**
     * ⭐⭐ The axes, which is what makes this two settings rather than one: follow the yaw, keep the
     * pitch. That is the isometric camera — it swings round with the player and holds its angle.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAxisCanBeKeptWhileTheRestFollow(GameTestHelper helper) {
        FollowCameraComponent camera = mounted(helper, OBJECT_YAW);
        camera.inheritPitch = false;   // and followViewRotation stays on

        Vector3f aimed = camera.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertEq(helper, "the yaw still follows", VIEW_YAW, aimed.x, 0.01f);
        assertEq(helper, "but the pitch is the object's, not the view's", 0f, aimed.y, 0.01f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ The body's orientation is part of the answer.
     *
     * <p>An object turned 30° on a body turned 90° points at 120°, not at 30°. Leaving the body out
     * gives a fixed camera that is correct only while its host faces north — which is exactly how
     * it would be authored and tested, and wrong the moment anything walks.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBodyTurnsTheCameraWithIt(GameTestHelper helper) {
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        ESObject root = new ESObject("CameraRig");
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.followViewRotation = false;
        root.addComponent(camera);
        var instance = PrefabInstance.in(ESGameTestHelpers.oneTree(root)).host(pig)
                .instantiate(ResourceLocation.parse("estest:camera_rig"));
        assertTrue(helper, "the tree was built", instance != null);
        camera = instance.root().getComponentInChildren(FollowCameraComponent.class);
        assertTrue(helper, "the instantiated tree carries the camera", camera != null);

        pig.setYRot(0f);
        pig.yBodyRot = 0f;
        pig.yBodyRotO = 0f;
        float facingNorth = camera.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f()).x;

        pig.yBodyRot = 90f;
        pig.yBodyRotO = 90f;
        float facingEast = camera.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f()).x;

        float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(facingEast - facingNorth));
        assertEq(helper, "the camera turned with the body (" + facingNorth + " -> " + facingEast + ")",
                90f, turned, 0.5f);
        helper.succeed();
    }
}
