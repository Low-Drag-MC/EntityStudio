package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.rpc.RpcKind;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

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

    private ControllerGameTest() {
    }

    /**
     * ⭐ <b>The component is registered</b>, so a prefab carrying one loads and an author can add it.
     *
     * <p>⚠️ A type a dedicated server does not know is discarded on load — <b>and it takes the whole
     * object under it with it</b>. A controller registered on the client alone would mean a prefab
     * that opens fine in the editor and arrives on a server missing a branch, which is the shape
     * this project has paid for before. This runs on the server, so getting an answer here is the
     * assertion.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theControllerIsATypeBothSidesKnow(GameTestHelper helper) {
        var type = ESComponents.of(ControllerComponent.TYPE);
        assertTrue(helper, "the controller type is registered on the side this runs on",
                type != null);
        assertTrue(helper, "and Player Input brings one, so a fresh prefab can turn its camera",
                ESComponents.of("player_input").companions().contains(ControllerComponent.TYPE));
        helper.succeed();
    }

    /**
     * <b>What a handler asks for is spent once, on the entity.</b> Unreal's {@code RotationInput} →
     * {@code UpdateRotation}.
     *
     * <p>⚠️ Through {@code Entity.turn}, whose scale is {@code 0.15} — these are vanilla's mouse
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
        assertEq(helper, "and then by the sum, in vanilla's units", before + 100f * 0.15f,
                entity.getYRot(), 1e-3f);

        // ⚠️ and the accumulator is empty, or every frame would re-apply the last one
        controller.updateRotation();
        assertEq(helper, "spending it twice turns nothing twice", before + 100f * 0.15f,
                entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A held look lock drops the ask, not the apply.</b> Unreal's line is
     * {@code RotationInput.Yaw += !IsLookInputIgnored() ? Val : 0.0f}
     * ({@code PlayerController.cpp:6087}) — inside {@code AddYawInput}.
     *
     * <p>⚠️ Which is the assertion at the end and the reason the check is where it is: if the lock
     * merely suppressed {@code updateRotation}, everything asked for while it was held would be
     * banked and the camera would <b>snap</b> the moment it came off. That is a worse bug than not
     * locking at all, and it is what the obvious implementation does.
     *
     * <p>⚠️⚠️ This also closes a hole the old placement had. The lock used to be checked only in
     * {@code MouseHandlerMixin}, where vanilla's mouse becomes a turn — and a prefab whose script
     * consumes the mouse itself never goes through that mixin, so a held camera turned anyway for
     * exactly the authors who had done the most work.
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
        assertEq(helper, "and nothing was waiting for the lock to come off",
                before, entity.getYRot(), 1e-4f);

        // and it turns again afterwards, or this would pass on a controller that never turns
        controller.addYawInput(100f);
        controller.updateRotation();
        assertEq(helper, "it still works once released", before + 100f * 0.15f,
                entity.getYRot(), 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Pointing the camera is not input, so the lock has nothing to say about it.</b> Unreal's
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
        // ⚠️ And the previous-frame angles came with it. The renderer interpolates FROM those, so a
        // cut that left them behind is drawn as a one-frame pan across the whole angle — which
        // looks like a camera bug and is a line of missing bookkeeping.
        assertEq(helper, "the renderer will not pan there", 90f, entity.yRotO, 1e-3f);
        assertEq(helper, "in pitch either", 20f, entity.xRotO, 1e-3f);
        helper.succeed();
    }

    /**
     * <b>The three calls that reach a player's own machine are client calls.</b>
     *
     * <p>⚠️⚠️⚠️ The kind is the whole of it. A player's request is built on their client and sent
     * upstream, so a lock taken on the server's copy gates a path nothing walks — {@code /es lock}
     * reported success and changed nothing for its whole first day. Declaring one of these
     * {@code SERVER} by mistake would put it straight back, and every behavioural test here would
     * still pass, because they all call the plain setters.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLocksCanBeTakenOnTheMachineThatProducesTheInput(GameTestHelper helper) {
        var schema = new ControllerComponent().rpcSchema();
        for (String call : new String[]{"ignore_move", "ignore_look", "reset_ignore"}) {
            var definition = schema.byName(call);
            assertTrue(helper, "the controller declares '" + call + "'", definition != null);
            assertEq(helper, "'" + call + "' goes to the owning client",
                    RpcKind.CLIENT, definition.kind());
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
     * <p>⚠️ It is <b>not</b> what holds the zeroing in {@code gatherInput}. That one decides what
     * the recorded request <i>says</i>, which matters on the wire and not here; a mutation sweep
     * proved this test indifferent to it, and {@code MoveInputGateTest} is where it is pinned.
     *
     * <p>⚠️ Against a control walking the same speed unlocked, because "it did not move" is also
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

        assertTrue(helper, "the control walked, or this proves nothing: "
                + (control.getZ() - controlFrom), control.getZ() - controlFrom > 1.0);
        assertEq(helper, "and the locked one stayed put", lockedFrom, locked.getZ(), 1e-3f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A prefab with no Controller on it still turns its view</b> — and by the same amount as
     * one that has it.
     *
     * <h2>⚠️⚠️⚠️ The regression this exists for</h2>
     *
     * <p>Reported from a world one commit after the controller landed: <i>"withered 原来就和 mc 玩家
     * 一样，鼠标移动控制镜头移动，现在不行了"</i>. Prefabs are <b>files</b>
     * ({@code PrefabLoader.write}), so the one already in somebody's project does not gain a
     * component because the code that builds the example gained one — and the companion that brings
     * a controller along only fires when a human clicks Add Component. The prefab claims the mouse
     * (its input context binds the axes) so vanilla stays out of the way, and then the handler
     * returned silently: <b>a camera that had simply stopped moving</b>, with nothing logged.
     *
     * <p>Both shapes asserted together, because the interesting property is that they agree. A test
     * that only checked the fallback would pass on a fallback that turned by some other amount, and
     * "the camera is half as sensitive on old prefabs" is exactly the kind of thing nobody reports
     * as a bug.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPrefabAuthoredBeforeControllersExistedStillTurnsItsView(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity old = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        StudioEntity now = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(4, 2, 1));

        var oldInput = inputOnly(helper, old, false);
        var nowInput = inputOnly(helper, now, true);

        oldInput.addControlRotation(100f, 0f);
        nowInput.addControlRotation(100f, 0f);
        // the controller batches to the end of the frame; nothing else in this test runs one
        MoverPrefabs.controller(now).updateRotation();

        assertEq(helper, "the prefab with a controller turned", 100f * 0.15f, now.getYRot(), 1e-3f);
        assertEq(helper, "and the one without it turned by exactly as much",
                now.getYRot(), old.getYRot(), 1e-4f);
        helper.succeed();
    }

    /** A body whose prefab carries a player input component, and a controller only if asked. */
    private static com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent inputOnly(
            GameTestHelper helper, StudioEntity entity, boolean withController) {
        var tree = MoverPrefabs.giveBody(entity, () -> {
            var root = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("Root");
            root.addComponent(
                    new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
            root.addComponent(new com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent());
            if (withController) {
                root.addComponent(new ControllerComponent());
            }
            return root;
        });
        if (tree == null) {
            helper.fail("the tree did not build");
        }
        return tree.root().getComponentInChildren(
                com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent.class);
    }

    private static StudioEntity spawn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MoverPrefabs.give(entity);
        return entity;
    }
}
