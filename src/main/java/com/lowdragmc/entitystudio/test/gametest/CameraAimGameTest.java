package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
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

    /**
     * ⚠️⚠️ <b>An unrotated fixed camera looks where the body looks</b>, not back at its face.
     *
     * <p>The lens looks down its object's −Z, the way the rig faces and the way the gizmo draws its
     * nose. It used to read +Z, which the tests above could not see — every one of them compares two
     * answers or checks an axis that stays level — while in the game it put a fixed camera in front
     * of the body, looking at it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnrotatedFixedCameraLooksWhereTheBodyLooks(GameTestHelper helper) {
        FollowCameraComponent camera = mounted(helper, 0f);
        camera.followViewRotation = false;

        Vector3f aimed = camera.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertEq(helper, "the body's yaw, which is 0, not its back (" + aimed.x + ")",
                0f, net.minecraft.util.Mth.wrapDegrees(aimed.x), 0.01f);
        assertEq(helper, "and level", 0f, aimed.y, 0.01f);
        helper.succeed();
    }

    // ---- what the editor draws: a body standing still, in the prefab's own space ----

    /** The camera as the editor has it: in a tree that rides nothing. */
    private static FollowCameraComponent resting(GameTestHelper helper, ESObject root) {
        var instance = PrefabInstance.in(ESGameTestHelpers.oneTree(root))
                .instantiate(ResourceLocation.parse("estest:camera_rest"));
        assertTrue(helper, "the tree was built", instance != null);
        // ⚠️ From the instance, for the reason mounted() gives
        FollowCameraComponent camera = instance.root().getComponentInChildren(FollowCameraComponent.class);
        assertTrue(helper, "the instantiated tree carries the camera", camera != null);
        return camera;
    }

    private static void assertNear(GameTestHelper helper, String label, Vector3f expected, Vector3f actual) {
        assertTrue(helper, label + ": expected " + expected + ", got " + actual,
                expected.distance(actual) < 1e-3f);
    }

    /**
     * ⭐⭐ <b>Behind the head, looking the way the rig faces.</b> The pivot is the eyes — a player's,
     * for a prefab with no body shape — and the lens is the arm's length behind it. A prefab faces −Z,
     * so behind is +Z.
     *
     * <p>This is the picture the gizmo used to get wrong: it drew the camera at the object, at the
     * feet, pointing where the arm starts.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theEditorPutsTheCameraBehindTheHead(GameTestHelper helper) {
        ESObject root = new ESObject("CameraRig");
        FollowCameraComponent authored = new FollowCameraComponent();
        authored.distance = 4f;
        root.addComponent(authored);

        CameraView view = resting(helper, root).restingView(true, new CameraView());

        float eyes = net.minecraft.world.entity.player.Player.DEFAULT_EYE_HEIGHT;
        assertNear(helper, "the arm starts at the eyes", new Vector3f(0f, eyes, 0f), view.pivot);
        assertNear(helper, "and the lens is four blocks behind them", new Vector3f(0f, eyes, 4f), view.position);
        assertNear(helper, "looking the way the rig faces", new Vector3f(0f, 0f, -1f), view.forward(new Vector3f()));
        helper.succeed();
    }

    /**
     * ⭐ The object moves the pivot <b>from the eyes</b> — an identity transform is vanilla's camera
     * — and the shoulder offsets slide the lens across the picture: right is the rig's right, +X.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theObjectAndTheShoulderOffsetsMoveTheRestingCamera(GameTestHelper helper) {
        ESObject root = new ESObject("CameraRig");
        ESObject carrier = new ESObject("Camera");
        carrier.transform().localPosition(new Vector3f(1f, 0.5f, 0f));
        FollowCameraComponent authored = new FollowCameraComponent();
        authored.distance = 4f;
        authored.sideOffset = 1f;
        authored.heightOffset = 0.5f;
        carrier.addComponent(authored);
        root.addChild(carrier);

        CameraView view = resting(helper, root).restingView(true, new CameraView());

        float eyes = net.minecraft.world.entity.player.Player.DEFAULT_EYE_HEIGHT;
        assertNear(helper, "the pivot is the object's offset from the eyes",
                new Vector3f(1f, eyes + 0.5f, 0f), view.pivot);
        assertNear(helper, "and the lens is across, up and back from it",
                new Vector3f(2f, eyes + 1f, 4f), view.position);
        // ⚠️ and in first person there is no arm to slide along
        CameraView inside = resting(helper, root).restingView(false, new CameraView());
        assertNear(helper, "first person sits on the pivot", inside.pivot, inside.position);
        helper.succeed();
    }

    /** A prefab that shapes its body says where the eyes are, as it does in the game (doc 28). */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBodyShapeSaysWhereTheEyesAre(GameTestHelper helper) {
        ESObject root = new ESObject("TallRig");
        root.addComponent(new com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent()
                .set(com.lowdragmc.entitystudio.core.movement.Stance.STANDING, 0.8f, 2.8f, 2.5f));
        root.addComponent(new FollowCameraComponent());

        CameraView view = resting(helper, root).restingView(true, new CameraView());

        assertEq(helper, "the eyes are the body shape's", 2.5f, view.pivot.y, 1e-4f);
        helper.succeed();
    }

    /**
     * ⭐ A fixed camera at rest looks down its object's −Z, and the resting pitch obeys the limits:
     * a camera that may only look down 30..60 does not rest level.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRestingCameraPointsWhereTheGameWouldPointIt(GameTestHelper helper) {
        ESObject root = new ESObject("CameraRig");
        ESObject carrier = new ESObject("Camera");
        Quaternionf turned = com.lowdragmc.entitystudio.core.movement.Orientation.toQuaternion(
                70f, 20f, 0f, new Quaternionf());
        carrier.transform().localRotation(turned);
        FollowCameraComponent fixed = new FollowCameraComponent();
        fixed.followViewRotation = false;
        carrier.addComponent(fixed);
        root.addChild(carrier);

        CameraView view = resting(helper, root).restingView(true, new CameraView());
        assertNear(helper, "a fixed camera looks down its object's -Z",
                turned.transform(new Vector3f(0f, 0f, -1f)), view.forward(new Vector3f()));

        ESObject limitedRoot = new ESObject("TopDown");
        FollowCameraComponent limited = new FollowCameraComponent();
        limited.pitchMin = 30f;
        limited.pitchMax = 60f;
        limitedRoot.addComponent(limited);
        Vector3f forward = resting(helper, limitedRoot).restingView(true, new CameraView())
                .forward(new Vector3f());
        assertEq(helper, "the view rests as low as the limits allow, 30 degrees down",
                (float) -Math.sin(Math.toRadians(30f)), forward.y, 1e-4f);
        helper.succeed();
    }
}
