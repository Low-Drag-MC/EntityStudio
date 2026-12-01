package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Who decides where a camera points, and where the editor draws it.
 *
 * <p>Unreal splits the first into a switch and three axes on the spring arm —
 * {@code bUsePawnControlRotation}, then {@code bInheritYaw/Pitch/Roll} ({@code USpringArmComponent}) — and the whole
 * point of having both is that an arm can follow on one axis and not on another. Before they existed, the object's
 * rotation did nothing at all: an author could turn it in the editor and see no change anywhere, which reads as a
 * broken transform rather than as a camera that is not steered that way.
 *
 * <p>A GameTest rather than a unit test, because the answer is composed: the object's
 * rotation is relative to a prefab tree, which is drawn against a half turn, on a body that has its
 * own orientation. A test that handed {@code aimedRotation} a bare quaternion would be checking the
 * three lines of arithmetic and none of the composition — and the composition is the part that has
 * a body in it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CameraAimGameTest {

    private CameraAimGameTest() {}

    /** Where the player is looking, in this test: a yaw and a pitch nothing else uses. */
    private static final float VIEW_YAW = 40f;

    private static final float VIEW_PITCH = -15f;

    /** What the arm's object is turned to, distinct from the view on every axis. */
    private static final float OBJECT_YAW = -110f;

    /**
     * An arm on an object turned to {@code objectYaw}, mounted on a pig facing north.
     *
     * <p>The pig's own facing is zeroed so the assertions can name absolute angles. That the
     * body's orientation is folded in at all is covered by {@link #theBodyTurnsTheArmWithIt}.
     */
    private static SpringArmComponent mounted(GameTestHelper helper, float objectYaw) {
        return mounted(helper, ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2)), objectYaw);
    }

    private static SpringArmComponent mounted(GameTestHelper helper, LivingEntity pig, float objectYaw) {
        pig.setYRot(0f);
        pig.yBodyRot = 0f;
        pig.yBodyRotO = 0f;

        ESObject root = new ESObject("CameraRig");
        ESObject boom = new ESObject("CameraBoom");
        boom.transform().localRotation(Orientation.toQuaternion(objectYaw, 0f, 0f, new Quaternionf()));
        boom.addComponent(new SpringArmComponent());
        root.addChild(boom);

        var instance = PrefabInstance.in(ESGameTestHelpers.oneTree(root))
                .host(pig)
                .instantiate(ResourceLocation.parse("estest:camera_rig"));
        assertTrue(helper, "the tree was built", instance != null);
        // From the instance, not the template. `instantiate` deep-copies, so the component built above is on an object
        // nothing owns — its tree() is null, `ownRotation` bails out with zeroes, and the assertions would pass by
        // looking at an arm the game never sees.
        SpringArmComponent mounted = instance.root().getComponentInChildren(SpringArmComponent.class);
        assertTrue(helper, "the instantiated tree carries the arm", mounted != null);
        return mounted;
    }

    /** The default: an arm looks where the player looks, and its object's rotation is ignored. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void followingTakesTheView(GameTestHelper helper) {
        SpringArmComponent arm = mounted(helper, OBJECT_YAW);

        Vector3f aimed = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertEq(helper, "yaw is the view's", VIEW_YAW, aimed.x, 0.01f);
        assertEq(helper, "pitch is the view's", VIEW_PITCH, aimed.y, 0.01f);
        helper.succeed();
    }

    /**
     * The switch: off, and the arm points where its object points.
     *
     * <p>This is the fixed camera — a shot in a cutscene, a security camera, a level with a set
     * angle. Without it, the only camera expressible was one welded to the player's mouse.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void notFollowingTakesTheObject(GameTestHelper helper) {
        SpringArmComponent arm = mounted(helper, OBJECT_YAW);
        arm.followViewRotation = false;

        Vector3f aimed = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertTrue(
                helper,
                "the view is not what came back: " + aimed.x,
                Math.abs(Mth.wrapDegrees(aimed.x - VIEW_YAW)) > 1f);
        assertEq(helper, "pitch comes from the object, which is level", 0f, aimed.y, 0.01f);
        helper.succeed();
    }

    /**
     * The axes, which is what makes this two settings rather than one: follow the yaw, keep the
     * pitch. That is the isometric camera — it swings round with the player and holds its angle.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAxisCanBeKeptWhileTheRestFollow(GameTestHelper helper) {
        SpringArmComponent arm = mounted(helper, OBJECT_YAW);
        arm.inheritPitch = false; // and followViewRotation stays on

        Vector3f aimed = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertEq(helper, "the yaw still follows", VIEW_YAW, aimed.x, 0.01f);
        assertEq(helper, "but the pitch is the object's, not the view's", 0f, aimed.y, 0.01f);
        helper.succeed();
    }

    /**
     * The body's orientation is part of the answer. An object turned 30° on a body turned 90° points at 120°, not at 30°. Leaving the body out
     * gives a fixed camera that is correct only while its host faces north — which is exactly how
     * it would be authored and tested, and wrong the moment anything walks.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBodyTurnsTheArmWithIt(GameTestHelper helper) {
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        SpringArmComponent arm = mounted(helper, pig, 0f);
        arm.followViewRotation = false;

        float facingNorth = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f()).x;

        pig.yBodyRot = 90f;
        pig.yBodyRotO = 90f;
        float facingEast = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f()).x;

        float turned = Math.abs(Mth.wrapDegrees(facingEast - facingNorth));
        assertEq(helper, "the arm turned with the body (" + facingNorth + " -> " + facingEast + ")", 90f, turned, 0.5f);
        helper.succeed();
    }

    /**
     * An axis not inherited is fixed in the world, even on a fixed arm: Unreal reads the arm's relative rotation
     * as a world angle for it, so the body that turns the rest of the arm does not turn that axis.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFixedArmsKeptYawDoesNotTurnWithTheBody(GameTestHelper helper) {
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        SpringArmComponent arm = mounted(helper, pig, OBJECT_YAW);
        arm.followViewRotation = false;
        arm.inheritYaw = false;

        float before = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f()).x;

        pig.yBodyRot = 90f;
        pig.yBodyRotO = 90f;
        float after = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f()).x;

        assertEq(
                helper,
                "the yaw stayed where it was as the body turned (" + before + " -> " + after + ")",
                0f,
                Mth.wrapDegrees(after - before),
                0.01f);
        assertEq(helper, "and it is the object's own", OBJECT_YAW, Mth.wrapDegrees(after), 0.01f);
        helper.succeed();
    }

    /**
     * Following, a kept yaw ignores the view and the body alike, while the pitch still follows the view.
     * The object's yaw in the prefab, as a world angle — not the object turned with the body.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFollowingArmsKeptYawStaysFixedInTheWorld(GameTestHelper helper) {
        var pig = ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2));
        SpringArmComponent arm = mounted(helper, pig, OBJECT_YAW);
        arm.inheritYaw = false; // and followViewRotation stays on

        Vector3f before = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        // the player turns a quarter, and the body with them
        pig.yBodyRot = 90f;
        pig.yBodyRotO = 90f;
        Vector3f after = arm.aimedRotation(VIEW_YAW + 90f, VIEW_PITCH, 1f, new Vector3f());

        assertEq(helper, "the yaw is the object's (" + before.x + ")", OBJECT_YAW, Mth.wrapDegrees(before.x), 0.01f);
        assertEq(
                helper,
                "and stays put as the view and the body turn (" + after.x + ")",
                OBJECT_YAW,
                Mth.wrapDegrees(after.x),
                0.01f);
        assertEq(helper, "the pitch still follows the view", VIEW_PITCH, after.y, 0.01f);
        helper.succeed();
    }

    /**
     * An unrotated fixed arm looks where the body looks, not back at its face. The arm looks down its object's −Z, the way the rig faces and the way the gizmo draws the
     * lens's nose. It used to read +Z, which the tests above could not see — every one of them
     * compares two answers or checks an axis that stays level — while in the game it put a fixed
     * camera in front of the body, looking at it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnrotatedFixedArmLooksWhereTheBodyLooks(GameTestHelper helper) {
        SpringArmComponent arm = mounted(helper, 0f);
        arm.followViewRotation = false;

        Vector3f aimed = arm.aimedRotation(VIEW_YAW, VIEW_PITCH, 1f, new Vector3f());

        assertEq(
                helper,
                "the body's yaw, which is 0, not its back (" + aimed.x + ")",
                0f,
                Mth.wrapDegrees(aimed.x),
                0.01f);
        assertEq(helper, "and level", 0f, aimed.y, 0.01f);
        helper.succeed();
    }

    // ---- what the editor draws: a body standing still, in the prefab's own space ----

    /** The tree as the editor has it: one that rides nothing. */
    private static PrefabInstance resting(GameTestHelper helper, ESObject root) {
        var instance = PrefabInstance.in(ESGameTestHelpers.oneTree(root))
                .instantiate(ResourceLocation.parse("estest:camera_rest"));
        assertTrue(helper, "the tree was built", instance != null);
        return instance;
    }

    /** The camera as the editor has it — from the instance, for the reason mounted() gives. */
    private static CameraComponent restingCamera(GameTestHelper helper, ESObject root) {
        CameraComponent camera = resting(helper, root).root().getComponentInChildren(CameraComponent.class);
        assertTrue(helper, "the instantiated tree carries the camera", camera != null);
        return camera;
    }

    /** The third-person template's rig: an arm on an object of its own, the lens on a child of it. */
    private static ESObject rig(ESObject root, SpringArmComponent arm, CameraComponent camera) {
        ESObject boom = new ESObject("CameraBoom");
        boom.addComponent(arm);
        ESObject lens = new ESObject("FollowCamera");
        lens.addComponent(camera);
        boom.addChild(lens);
        root.addChild(boom);
        return boom;
    }

    private static SpringArmComponent arm(float length) {
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = length;
        return arm;
    }

    private static void assertNear(GameTestHelper helper, String label, Vector3f expected, Vector3f actual) {
        assertTrue(helper, label + ": expected " + expected + ", got " + actual, expected.distance(actual) < 1e-3f);
    }

    private static void assertNear(GameTestHelper helper, String label, Vector3f expected, Vector3d actual) {
        assertNear(helper, label, expected, actual.get(new Vector3f()));
    }

    /**
     * Behind the head, looking the way the rig faces. The pivot is the eyes — a player's,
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
        rig(root, arm(4f), new CameraComponent());

        CameraView view = restingCamera(helper, root).restView(true, new CameraView());

        float eyes = Player.DEFAULT_EYE_HEIGHT;
        assertNear(helper, "the arm starts at the eyes", new Vector3f(0f, eyes, 0f), view.pivot);
        assertNear(helper, "and the lens is four blocks behind them", new Vector3f(0f, eyes, 4f), view.position);
        assertNear(helper, "looking the way the rig faces", new Vector3f(0f, 0f, -1f), view.forward(new Vector3f()));
        helper.succeed();
    }

    /**
     * The arm's object moves the pivot from the eyes — an identity transform is vanilla's
     * camera — and the socket offset slides the lens across the picture: right is the rig's right, +X.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theArmsObjectAndSocketOffsetMoveTheRestingCamera(GameTestHelper helper) {
        ESObject root = new ESObject("CameraRig");
        SpringArmComponent arm = arm(4f);
        arm.socketOffset.set(1f, 0.5f, 0f);
        rig(root, arm, new CameraComponent()).transform().localPosition(new Vector3f(1f, 0.5f, 0f));

        CameraView view = restingCamera(helper, root).restView(true, new CameraView());

        float eyes = Player.DEFAULT_EYE_HEIGHT;
        assertNear(
                helper,
                "the pivot is the arm's object's offset from the eyes",
                new Vector3f(1f, eyes + 0.5f, 0f),
                view.pivot);
        assertNear(
                helper, "and the lens is across, up and back from it", new Vector3f(2f, eyes + 1f, 4f), view.position);
        // and in first person the arm folds onto its pivot
        CameraView inside = restingCamera(helper, root).restView(false, new CameraView());
        assertTrue(helper, "first person sits on the pivot", inside.pivot.distance(inside.position) < 1e-4);
        helper.succeed();
    }

    /**
     * The lens hangs off the end of the arm, and its object's own transform is relative
     * to that end — Unreal's {@code FollowCamera} attached to {@code CameraBoom}'s socket. Moving the
     * lens's object moves the lens across the end; turning it tips the shot while the arm keeps
     * following the view. What a single camera component could not do, and the reason it was split.
     *
     * <p>And the lens's object is there, as the tree sees it: its world matrix is the end of
     * the arm times its own transform ({@code SpringArmComponent.childSpace}), which is what anything
     * else hung off the arm — a light, a mesh — is placed by.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLensHangsOffTheEndOfTheArm(GameTestHelper helper) {
        ESObject root = new ESObject("CameraRig");
        ESObject lens = rig(root, arm(4f), new CameraComponent()).childObjects().get(0);
        Quaternionf tipped = new Quaternionf().rotationX((float) Math.toRadians(-20f));
        lens.transform().localPosition(new Vector3f(0f, 0.3f, 0f));
        lens.transform().localRotation(tipped);

        PrefabInstance tree = resting(helper, root);
        CameraComponent camera = tree.root().getComponentInChildren(CameraComponent.class);
        assertTrue(helper, "the instantiated tree carries the camera", camera != null);
        CameraView view = camera.restView(true, new CameraView());

        float eyes = Player.DEFAULT_EYE_HEIGHT;
        // at rest the end of the arm is square to the prefab, so the lens's transform reads as is
        assertNear(
                helper,
                "the lens is its object's offset from the end of the arm",
                new Vector3f(0f, eyes + 0.3f, 4f),
                view.position);
        assertNear(
                helper,
                "and looks where its object is turned: twenty degrees down",
                tipped.transform(new Vector3f(0f, 0f, -1f)),
                view.forward(new Vector3f()));
        assertNear(helper, "the arm still starts at the eyes", new Vector3f(0f, eyes, 0f), view.pivot);

        Matrix4f world = camera.owner().transform().localToWorld();
        assertNear(
                helper,
                "the lens's object is where the camera is",
                view.position.get(new Vector3f()),
                world.getTranslation(new Vector3f()));
        assertNear(
                helper,
                "and faces the same way",
                view.forward(new Vector3f()),
                world.getNormalizedRotation(new Quaternionf()).transform(new Vector3f(0f, 0f, -1f)));

        // first person folds the arm, and the lens's own transform with it
        CameraView inside = camera.restView(false, new CameraView());
        assertNear(helper, "first person is on the pivot", new Vector3f(0f, eyes, 0f), inside.position);
        assertNear(helper, "looking along the arm's aim", new Vector3f(0f, 0f, -1f), inside.forward(new Vector3f()));
        helper.succeed();
    }

    /** The same lens on an arm whose object is twice the size: hung further out, turned the same. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLensOnAScaledArmLooksTheWayItsObjectIsTurned(GameTestHelper helper) {
        ESObject root = new ESObject("CameraRig");
        ESObject boom = rig(root, arm(4f), new CameraComponent());
        boom.transform().localScale(new Vector3f(2f));
        ESObject lens = boom.childObjects().get(0);
        Quaternionf tipped = new Quaternionf().rotationX((float) Math.toRadians(-20f));
        lens.transform().localRotation(tipped);

        CameraView view = restingCamera(helper, root).restView(true, new CameraView());
        assertTrue(
                helper,
                "a turn, not a turn and a scale: " + view.rotation,
                Math.abs(view.rotation.lengthSquared() - 1) < 1e-4f);
        assertNear(
                helper,
                "looking where its object is turned",
                tipped.transform(new Vector3f(0f, 0f, -1f)),
                view.forward(new Vector3f()));
        assertNear(
                helper, "up as its object has it", tipped.transform(new Vector3f(0f, 1f, 0f)), view.up(new Vector3f()));
        helper.succeed();
    }

    /** A fixed camera with no arm under an object twice the size still looks down its object's −Z. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFixedCameraUnderAScaledObjectLooksDownItsZ(GameTestHelper helper) {
        Quaternionf turned = Orientation.toQuaternion(70f, 20f, 0f, new Quaternionf());
        ESObject root = new ESObject("FixedCamera");
        ESObject scaled = new ESObject("Big");
        scaled.transform().localScale(new Vector3f(2f));
        ESObject carrier = new ESObject("Camera");
        carrier.transform().localRotation(new Quaternionf(turned));
        CameraComponent fixed = new CameraComponent();
        fixed.followViewRotation = false;
        carrier.addComponent(fixed);
        scaled.addChild(carrier);
        root.addChild(scaled);

        CameraView view = restingCamera(helper, root).restView(true, new CameraView());
        assertTrue(
                helper,
                "a turn, not a turn and a scale: " + view.rotation,
                Math.abs(view.rotation.lengthSquared() - 1) < 1e-4f);
        assertNear(
                helper,
                "down its object's -Z",
                turned.transform(new Vector3f(0f, 0f, -1f)),
                view.forward(new Vector3f()));
        helper.succeed();
    }

    /** A prefab that shapes its body says where the eyes are, as it does in the game (doc 28). */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBodyShapeSaysWhereTheEyesAre(GameTestHelper helper) {
        ESObject root = new ESObject("TallRig");
        root.addComponent(new BodyShapeComponent().standing(0.8f, 2.8f, 2.5f));
        root.addComponent(new CameraComponent());

        CameraView view = restingCamera(helper, root).restView(true, new CameraView());

        assertEq(helper, "the eyes are the body shape's", 2.5f, (float) view.pivot.y, 1e-4f);
        helper.succeed();
    }

    /**
     * A fixed camera at rest looks down its object's −Z — an arm that does not follow the view,
     * and a camera with no arm that does not either — and the resting pitch obeys the limits: a
     * camera that may only look down 30..60 does not rest level.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRestingCameraPointsWhereTheGameWouldPointIt(GameTestHelper helper) {
        Quaternionf turned = Orientation.toQuaternion(70f, 20f, 0f, new Quaternionf());
        Vector3f down = turned.transform(new Vector3f(0f, 0f, -1f));

        ESObject armRoot = new ESObject("FixedArm");
        SpringArmComponent fixedArm = arm(4f);
        fixedArm.followViewRotation = false;
        rig(armRoot, fixedArm, new CameraComponent()).transform().localRotation(new Quaternionf(turned));
        assertNear(
                helper,
                "a fixed arm looks down its object's -Z, and its lens with it",
                down,
                restingCamera(helper, armRoot).restView(true, new CameraView()).forward(new Vector3f()));

        ESObject bareRoot = new ESObject("FixedCamera");
        ESObject carrier = new ESObject("Camera");
        carrier.transform().localRotation(new Quaternionf(turned));
        CameraComponent fixed = new CameraComponent();
        fixed.followViewRotation = false;
        carrier.addComponent(fixed);
        bareRoot.addChild(carrier);
        assertNear(
                helper,
                "and so does a fixed camera with no arm",
                down,
                restingCamera(helper, bareRoot).restView(true, new CameraView()).forward(new Vector3f()));

        ESObject limitedRoot = new ESObject("TopDown");
        CameraComponent limited = new CameraComponent();
        limited.pitchMin = 30f;
        limited.pitchMax = 60f;
        rig(limitedRoot, arm(4f), limited);
        Vector3f forward = restingCamera(helper, limitedRoot)
                .restView(true, new CameraView())
                .forward(new Vector3f());
        assertEq(
                helper,
                "the view rests as low as the limits allow, 30 degrees down",
                (float) -Math.sin(Math.toRadians(30f)),
                forward.y,
                1e-4f);
        helper.succeed();
    }

    /** A camera — on an arm, or with none — in a rig instantiated on a pig, as the game builds it. */
    private static CameraComponent mountedCamera(GameTestHelper helper, boolean onAnArm) {
        ESObject root = new ESObject("CameraRig");
        if (onAnArm) {
            rig(root, arm(4f), new CameraComponent());
        } else {
            ESObject lens = new ESObject("Lens");
            lens.addComponent(new CameraComponent());
            root.addChild(lens);
        }
        var instance = PrefabInstance.in(ESGameTestHelpers.oneTree(root))
                .host(ESGameTestHelpers.pig(helper, new BlockPos(2, 2, 2)))
                .instantiate(ResourceLocation.parse("estest:camera_follows_view"));
        assertTrue(helper, "the tree was built", instance != null);
        CameraComponent camera = instance.root().getComponentInChildren(CameraComponent.class);
        assertTrue(helper, "it carries the camera", camera != null && (camera.arm() != null) == onAnArm);
        return camera;
    }

    /**
     * Which cameras turn with the view, and so are what an aim's crosshair is seen through (the client publishes only
     * those, {@code ESCameraDriver.publishAim}): an arm following the view in yaw and pitch — the shoulder camera — and
     * a camera with no arm looking where the player looks. An arm at a fixed angle — top-down, side-on — or one that
     * keeps its own yaw or pitch, and a fixed camera with no arm, do not: their picture's middle is the body, and an aim
     * goes the way the body faces.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyACameraTurningWithTheViewIsWhereTheAimIsSeenFrom(GameTestHelper helper) {
        CameraComponent shoulder = mountedCamera(helper, true);
        assertTrue(helper, "⭐ an arm following the view: the crosshair's", shoulder.followsView());
        SpringArmComponent arm = shoulder.arm();
        arm.followViewRotation = false;
        assertTrue(helper, "⭐ an arm at a fixed angle: not", !shoulder.followsView());
        arm.followViewRotation = true;
        arm.inheritPitch = false;
        assertTrue(helper, "⭐ an arm keeping its own pitch: not", !shoulder.followsView());
        arm.inheritPitch = true;
        arm.inheritYaw = false;
        assertTrue(helper, "an arm keeping its own yaw: not", !shoulder.followsView());
        arm.inheritYaw = true;
        arm.inheritRoll = false;
        assertTrue(helper, "its own roll changes nothing — the view has none", shoulder.followsView());

        CameraComponent bare = mountedCamera(helper, false);
        assertTrue(helper, "no arm, looking where the player looks: the crosshair's", bare.followsView());
        bare.followViewRotation = false;
        assertTrue(helper, "⭐ no arm, a fixed shot: not", !bare.followsView());
        helper.succeed();
    }
}
