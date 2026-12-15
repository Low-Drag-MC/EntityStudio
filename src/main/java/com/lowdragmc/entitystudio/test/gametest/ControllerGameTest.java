package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * <b>The controller, on a real body.</b> Unreal's {@code AController}: where the view is aimed, and
 * the two locks.
 *
 * <p>{@code InputLockTest} counts, {@code MoveInputGateTest} proves the mover asks — both without a
 * world. What needs one is the half that writes to an entity: {@code Entity.turn}, the pitch clamp,
 * and the registration that decides whether an author can put the component on a prefab at all.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ControllerGameTest {

    private ControllerGameTest() {}

    /**
     * <b>The component is registered</b>, so a prefab carrying one loads and an author can add it.
     *
     * <p>A type a dedicated server does not know loads as an inert placeholder (data kept, behaviour
     * gone): a controller registered on the client alone would open fine in the editor and do nothing
     * on a server. This runs on the server, so making one here is the assertion. Through
     * {@link ESComponents#create}, not {@code of}: {@code of} answers an unregistered id too.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theControllerIsATypeBothSidesKnow(GameTestHelper helper) {
        assertTrue(
                helper,
                "the controller type is registered on the side this runs on",
                ESComponents.create(ControllerComponent.TYPE) instanceof ControllerComponent);
        assertTrue(
                helper,
                "and Player Input brings one, so a fresh prefab can turn its camera",
                ESComponents.of("player_input").companions().contains(ControllerComponent.TYPE));
        helper.succeed();
    }

    /**
     * <b>What a handler asks for is spent once, on the entity.</b> Unreal's {@code RotationInput} →
     * {@code UpdateRotation}.
     *
     * <p>Through {@code Entity.turn}, whose scale is {@code 0.15} — these are vanilla's mouse
     * units, not degrees, which is what lets a script hand the mouse axis straight through and get
     * exactly the turn the game would have made.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoAsksInOneFrameTurnTheBodyOnceAndByTheirSum(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        ControllerComponent controller = MoverPrefabs.controller(entity);
        float before = entity.getYRot();

        controller.addYawInput(40f);
        controller.addYawInput(60f);
        assertEq(helper, "nothing has turned until it is spent", before, entity.getYRot(), 1e-4f);

        controller.updateRotation();
        assertEq(helper, "and then by the sum, in vanilla's units", before + 100f * 0.15f, entity.getYRot(), 1e-3f);

        // and the accumulator is empty, or every frame would re-apply the last one
        controller.updateRotation();
        assertEq(helper, "spending it twice turns nothing twice", before + 100f * 0.15f, entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    /**
     * <b>A held look lock drops the ask, not the apply.</b> Unreal's {@code APlayerController::AddYawInput} adds to
     * {@code RotationInput.Yaw} only when {@code !IsLookInputIgnored()}.
     *
     * <p>Which is the assertion at the end and the reason the check is where it is: if the lock
     * merely suppressed {@code updateRotation}, everything asked for while it was held would be
     * banked and the camera would <b>snap</b> the moment it came off — worse than not locking at all,
     * and what the obvious implementation does.
     *
     * <p>It also covers scripts that consume the mouse themselves: a lock checked only in
     * {@code MouseHandlerMixin}, where vanilla's mouse becomes a turn, once let their camera turn
     * anyway.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLockedCameraDoesNotTurnAndDoesNotBankTheTurnEither(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        ControllerComponent controller = MoverPrefabs.controller(entity);
        float before = entity.getYRot();

        controller.setIgnoreLookInput(true);
        controller.addYawInput(100f);
        controller.updateRotation();
        assertEq(helper, "the camera is held", before, entity.getYRot(), 1e-4f);

        controller.setIgnoreLookInput(false);
        controller.updateRotation();
        assertEq(helper, "and nothing was waiting for the lock to come off", before, entity.getYRot(), 1e-4f);

        // and it turns again afterwards, or this would pass on a controller that never turns
        controller.addYawInput(100f);
        controller.updateRotation();
        assertEq(helper, "it still works once released", before + 100f * 0.15f, entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    /**
     * <b>Pointing the camera is not input, so the lock has nothing to say about it.</b> Unreal's
     * {@code SetControlRotation} is not gated either, and the asymmetry is the point: a cutscene
     * takes the look lock <i>in order to</i> aim the camera itself, and one that could not would
     * have locked itself out of the thing it locked everyone else out for.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLockedCameraCanStillBePointedOutright(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        ControllerComponent controller = MoverPrefabs.controller(entity);

        controller.setIgnoreLookInput(true);
        controller.setControlRotation(90f, 20f);

        assertEq(helper, "the cutscene aimed it", 90f, controller.controlYaw(), 1e-3f);
        assertEq(helper, "pitch too", 20f, controller.controlPitch(), 1e-3f);
        // And the previous-frame angles came with it. The renderer interpolates FROM those, so a
        // cut that left them behind is drawn as a one-frame pan across the whole angle.
        assertEq(helper, "the renderer will not pan there", 90f, entity.yRotO, 1e-3f);
        assertEq(helper, "in pitch either", 20f, entity.xRotO, 1e-3f);
        helper.succeed();
    }

    /**
     * <b>The view as a rotation is an object's</b>: its front, {@code -Z}, looks where the entity's own angles look, so
     * Get Control Rotation can go to Set World Rotation as it is. Past straight up is held there; a view has no roll.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theViewAsARotationLooksWhereTheEntityLooks(GameTestHelper helper) {
        StudioEntity entity = spawn(helper);
        ControllerComponent controller = MoverPrefabs.controller(entity);

        controller.setControlRotation(new Vector3f(20f, 30f, 0f));
        Vector3f front =
                ESTransform.fromDegrees(controller.getControlRotation()).transform(new Vector3f(0, 0, -1));
        Vec3 look = Vec3.directionFromRotation(entity.getXRot(), entity.getYRot());
        assertTrue(
                helper,
                "the rotation's front is the entity's look: " + front + " and " + look,
                // Mth's sine table is good to about 1e-4
                front.distance((float) look.x, (float) look.y, (float) look.z) < 1e-3f);
        assertTrue(helper, "up, west of north: " + look, look.y > 0 && look.x < 0 && look.z < 0);

        controller.setControlRotation(new Vector3f(120f, 540f, 30f));
        assertEq(helper, "past straight up is held there", -90f, entity.getXRot(), 1e-3f);
        assertEq(helper, "yaw 540 faces south, the entity's 0", 0f, entity.getYRot(), 1e-3f);
        Vector3f read = controller.getControlRotation();
        assertEq(helper, "and reads back straight up", 90f, read.x, 1e-3f);
        assertEq(helper, "with no roll", 0f, read.z, 0f);
        helper.succeed();
    }

    /**
     * <b>The three calls that reach a player's own machine are client calls.</b>
     *
     * <p>The kind is the whole of it. A player's request is built on their client and sent upstream,
     * so a lock taken on the server's copy gates a path nothing walks ({@code /es lock} once reported
     * success and changed nothing). Declaring one of these {@code SERVER} by mistake would bring that
     * back and still pass every behavioural test here, because they all call the plain setters.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLocksCanBeTakenOnTheMachineThatProducesTheInput(GameTestHelper helper) {
        var schema = new ControllerComponent().rpcSchema();
        for (String call : new String[] {"ignore_move", "ignore_look", "reset_ignore"}) {
            var definition = schema.byName(call);
            assertTrue(helper, "the controller declares '" + call + "'", definition != null);
            assertEq(helper, "'" + call + "' goes to the owning client", RpcKind.CLIENT, definition.kind());
        }
        helper.succeed();
    }

    /**
     * <b>A producer's walk is locked too</b>, through the whole chain rather than at one call.
     *
     * <p>A producer does not use {@code addInputVector}: {@code WalkForwardComponent}, and every
     * author's input script, writes forward and strafe into the request the mover is assembling.
     * That request comes back round through {@code MoveIntent.applyTo}, which <i>does</i> end in
     * {@code addInputVector} — so this walks the long way to the same gate, which is worth one test
     * because "the lock covers keys but not AI" is a plausible thing to be wrong.
     *
     * <p>It does <b>not</b> pin the zeroing in {@code gatherInput}, which decides what the recorded
     * request <i>says</i> — that matters on the wire, this test is indifferent to it, and
     * {@code MoveInputGateTest} pins it.
     *
     * <p>Against a control walking the same speed unlocked, because "it did not move" is also
     * what a test that forgot to set a speed reports.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLockedBodyIgnoresItsOwnProducersToo(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity locked = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        StudioEntity control = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 2, 1));
        MoverPrefabs.give(locked);
        MoverPrefabs.give(control);
        MoverPrefabs.walk(locked, 4f);
        MoverPrefabs.walk(control, 4f);
        MoverPrefabs.controller(locked).setIgnoreMoveInput(true);

        double lockedFrom = locked.getZ();
        double controlFrom = control.getZ();
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(locked);
            ESGameTestHelpers.tick(control);
        }

        assertTrue(
                helper,
                "the control walked, or this proves nothing: " + (control.getZ() - controlFrom),
                control.getZ() - controlFrom > 1.0);
        assertEq(helper, "and the locked one stayed put", lockedFrom, locked.getZ(), 1e-3f);
        helper.succeed();
    }

    /**
     * <b>A turn asked for from Java is spent with no script listening.</b> Unreal's {@code PlayerTick} runs
     * {@code UpdateRotation} every frame; ours ran it only after a frame of {@code Input Action} entries, so on a body
     * no script steered {@code addYawInput} piled up and never turned anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnAskedFromJavaIsSpentWithNoScriptListening(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Steered");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            root.addComponent(new ControllerComponent());
            return root;
        });
        PlayerInputComponent input = ESEntityRuntime.find(entity, PlayerInputComponent.class);
        ControllerComponent controller = MoverPrefabs.controller(entity);
        if (input == null || controller == null) {
            helper.fail("the tree did not build a player input and a controller");
            return;
        }
        assertTrue(helper, "the body is steered from here", input.steeredHere());
        assertTrue(helper, "and nothing listens", input.inputListenerCount() == 0);
        float before = entity.getYRot();

        controller.addYawInput(100f);
        input.updateFrame(1f / 60f);
        assertEq(helper, "the frame spent it", before + 100f * 0.15f, entity.getYRot(), 1e-3f);

        input.updateFrame(1f / 60f);
        assertEq(helper, "once", before + 100f * 0.15f, entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    private static StudioEntity spawn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        return entity;
    }
}
