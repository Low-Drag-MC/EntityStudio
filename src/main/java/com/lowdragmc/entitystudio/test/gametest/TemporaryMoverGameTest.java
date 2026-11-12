package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.layered.JumpToMove;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMoverComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * <b>A body with no mover can still be knocked about</b> — {@link TemporaryMovers}.
 *
 * <p>The subject is a pig, for the reason {@code ESMountGameTest} gives: it is not one of our entity
 * types, it has no prefab, nobody wrote a line of code for it, and a knock-up should work on it
 * anyway. A layered move needs a {@code MoveState} and a pig has none, so the question these answer
 * is whether one can be <b>lent</b> and, just as importantly, <b>taken back</b>.
 *
 * <p>⚠️ A GameTest rather than a JUnit because this registers a component type and mounts a prefab:
 * both are registry work, and the registries only exist in a loaded game.
 */
@GameTestHolder(EntityStudio.MODID)
public final class TemporaryMoverGameTest {

    private TemporaryMoverGameTest() {}

    private static Pig spawnPig(GameTestHelper helper) {
        return ESGameTestHelpers.pig(helper, new BlockPos(1, 3, 1));
    }

    /** Ticks the entity and its EntityStudio trees, which is what builds a mount that just arrived. */
    private static void tick(Pig pig, int times) {
        for (int i = 0; i < times; i++) {
            ESGameTestHelpers.tick(pig);
        }
    }

    /**
     * ⭐⭐⭐ <b>The whole loop: lend, run, hand back.</b>
     *
     * <p>Every step of it is load-bearing and each fails differently. No mount and the move has
     * nowhere to live. A mount that builds but never receives the move is a mover that does nothing
     * — the case {@link TemporaryMovers#start} queues through {@code PENDING} for, because on the
     * tick the mount is added the tree does not exist yet. And a mount that is never removed leaves
     * vanilla unable to move the pig for the rest of its life, because {@code DrivenEntities} keeps
     * answering that something else is in charge.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aPigWithNoMoverIsLentOneAndGetsItBack(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        assertTrue(helper, "a fresh pig is not driven by anything", DrivenEntities.drivingMover(pig) == null);

        assertTrue(helper, "the launch is accepted", TemporaryMovers.start(pig, JumpToMove.of(0f, 2f, 0.5f)));
        assertTrue(helper, "and the mount is on it straight away", TemporaryMovers.isLent(pig));

        tick(pig, 2);
        MovementComponent lent = DrivenEntities.drivingMover(pig);
        assertTrue(helper, "the lent mover is built and in charge", lent != null);
        assertEq(
                helper,
                "and the move it was lent for is running",
                1,
                lent.state().layered.size());

        // 0.5s of arc, then the grace window before the passenger gives up on an empty group
        tick(pig, 15 + TemporaryMoverComponent.GRACE_TICKS + 5);
        assertTrue(helper, "the mount is gone once nothing is pushing it any more", !TemporaryMovers.isLent(pig));
        assertTrue(helper, "so vanilla has the body back", DrivenEntities.drivingMover(pig) == null);
        helper.succeed();
    }

    /**
     * ⭐ <b>A mover lent to a minecart reads and writes its facing in one convention</b>: a cart's {@code yRot} is
     * measured from east, a quarter turn from a body's — read back as a body's, the mover starts facing the way the cart
     * does, and what it writes back is the cart's {@code yRot} again. Read converted and written raw, the cart turned a
     * quarter turn on the mover's first tick, and kept it after.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aMoverLentToAMinecartLeavesItFacingAsItWas(GameTestHelper helper) {
        var cart = helper.spawn(EntityType.MINECART, new BlockPos(1, 3, 1));
        cart.setYRot(30f);
        cart.yRotO = 30f;
        assertTrue(helper, "the lift is accepted", TemporaryMovers.start(cart, JumpToMove.of(0f, 1f, 0.5f)));
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(cart);
        }
        MovementComponent lent = DrivenEntities.drivingMover(cart);
        assertTrue(helper, "the lent mover is in charge", lent != null);
        assertTrue(
                helper,
                "it faces as the cart does, a body's way: " + lent.state().yaw,
                Math.abs(Mth.wrapDegrees(lent.state().yaw - (30f - 90f))) < 1e-3f);
        assertTrue(
                helper,
                "⭐ and the cart's own facing is as it was: " + cart.getYRot(),
                Math.abs(Mth.wrapDegrees(cart.getYRot() - 30f)) < 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A body that already has a mover is never lent a second one.</b> Two movers on one body
     * is two things writing one velocity, which does not throw and presents as an entity travelling
     * at about twice the speed it animates at.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aBodyThatAlreadyHasAMoverIsNotLentAnother(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        MovementComponent own = entity.movement();
        assertTrue(helper, "the fixture has its own mover", own != null);

        assertTrue(
                helper,
                "the push is accepted",
                TemporaryMovers.start(
                        entity,
                        LinearVelocityMove.push(new Vector3f(0f, 0f, 4f), 0.5f, MoveMixMode.ADDITIVE_VELOCITY)));

        assertTrue(helper, "nothing was mounted", !TemporaryMovers.isLent(entity));
        assertEq(
                helper,
                "and the move went into the mover it already had",
                1,
                own.state().layered.size());
        assertTrue(helper, "which is still the one driving", DrivenEntities.drivingMover(entity) == own);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A mount left behind by a crash cleans itself up.</b> The mount attachment is serialised
     * with the entity, so a server that stopped mid-launch brings it back with an empty group. The
     * passenger treats that exactly as it treats a finished launch, which is what it is — without
     * this, one unlucky shutdown leaves a mob that vanilla will never move again.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aMountWithNothingToDoTakesItselfOff(GameTestHelper helper) {
        Pig pig = spawnPig(helper);
        IESEntity studio = IESEntity.of(pig);
        studio.addESMount(new ESMount(TemporaryMovers.MOUNT_ID, TemporaryMovers.PREFAB, ESMountFlags.LOGIC));

        tick(pig, TemporaryMoverComponent.GRACE_TICKS + 5);
        assertTrue(helper, "a mount nothing ever queued a move on removes itself", !TemporaryMovers.isLent(pig));
        helper.succeed();
    }

    /**
     * The built-in resolves with no file anywhere — which is the whole reason {@link BuiltInPrefabs}
     * exists, and the thing a dedicated server with an empty asset library depends on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theLentPrefabNeedsNoFile(GameTestHelper helper) {
        assertTrue(helper, "it is registered", BuiltInPrefabs.has(TemporaryMovers.PREFAB));
        var built = BuiltInPrefabs.instantiate(TemporaryMovers.PREFAB);
        assertTrue(helper, "and it builds a tree", built != null);
        assertTrue(helper, "with a mover on it", built.getComponent(MovementComponent.class) != null);
        assertTrue(
                helper,
                "and the passenger that takes it away again",
                built.getComponent(TemporaryMoverComponent.class) != null);

        var second = BuiltInPrefabs.instantiate(TemporaryMovers.PREFAB);
        assertTrue(helper, "and every instantiation is its own tree", second != built);
        helper.succeed();
    }
}
