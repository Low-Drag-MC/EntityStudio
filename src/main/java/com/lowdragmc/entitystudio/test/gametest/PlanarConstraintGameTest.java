package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.modifier.PlaneConstraintModifier;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * A body locked to a plane, in a world that keeps trying to move it off one — Unreal's {@code bConstrainToPlane}, end
 * to end.
 *
 * <p>The tests that matter are those where something other than the solver moves the body. The direction half is
 * arithmetic, covered by {@code PlanarConstraintTest}; only a real world shows that a shove, a teleport or vanilla's
 * collision resolution does not walk a constrained body off its rail.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlanarConstraintGameTest {

    private PlanarConstraintGameTest() {}

    private static final float EPS = 1e-3f;

    private static StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    /** Locks the mover to the plane of constant Z that it is standing on right now. */
    private static double lockToItsOwnZ(StudioEntity entity) {
        MovementComponent mover = entity.movement();
        mover.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane = true;
        mover.settings()
                .get(PlanarConstraintSettings.TYPE)
                .planeConstraintNormal
                .set(0f, 0f, 1f);
        mover.settings().get(PlanarConstraintSettings.TYPE).planeConstraintOffset = entity.getZ();
        return entity.getZ();
    }

    /**
     * How far off its plane the body is, in blocks.
     *
     * <p>Assert on this distance, never on the coordinate: GameTest places structures anywhere (this suite has run at
     * Z = 10,875,603), and a float assertion on coordinates that large measures float resolution — every assertion in
     * this file's first version failed that way, by almost exactly half a block.
     */
    private static double offPlane(StudioEntity entity, double plane) {
        return entity.getZ() - plane;
    }

    /**
     * Driving straight at the plane gets nowhere: the body stays put on the constrained axis and is still free on the
     * others, which is the difference between a constraint and a freeze.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aConstrainedBodyCannotBeWalkedOffItsPlane(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        ESGameTestHelpers.tick(entity);
        double plane = lockToItsOwnZ(entity);
        double x = entity.getX();

        for (int i = 0; i < 20; i++) {
            entity.movement().addInputVector(0.6f, 0f, 0.8f); // mostly across the plane
            ESGameTestHelpers.tick(entity);
        }

        EntityStudio.LOGGER.info(
                "[es] constrained body moved x {} off-plane {}", entity.getX() - x, offPlane(entity, plane));
        assertTrue(
                helper,
                "it has not left the plane, off by " + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);
        assertTrue(
                helper,
                "and it did travel along it, so this is a constraint and not a freeze",
                Math.abs(entity.getX() - x) > 0.3);
        assertEq(
                helper,
                "with no velocity banked on the locked axis",
                0f,
                entity.movement().state().velocity.z,
                EPS);
        helper.succeed();
    }

    /**
     * Shoved off it, the body comes back. The half the solver cannot do: moved by something that never went through a
     * proposal — as vanilla's collision, a boat, a piston or another entity's push does — the solver never notices.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyShovedOffItsPlaneIsPulledBack(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        ESGameTestHelpers.tick(entity);
        double plane = lockToItsOwnZ(entity);

        // shoved, by nothing the mover proposed or ever saw
        entity.setPos(entity.getX(), entity.getY(), plane + 0.4);
        assertTrue(helper, "it really is off the plane", Math.abs(offPlane(entity, plane)) > 0.3);

        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        EntityStudio.LOGGER.info("[es] shoved body settled {} off its plane", offPlane(entity, plane));
        assertTrue(
                helper,
                "and it is back on it, off by " + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);
        helper.succeed();
    }

    /**
     * Being pulled back is not reported as hitting something. The recorder measures what the world refused against what
     * was attempted, and the correction changes what is attempted: with the two wrappers nested the wrong way round,
     * every tick of a constrained body would raise a phantom impact.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void beingHeldOnThePlaneIsNotAnImpact(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        // settled first: a freshly spawned body falls the last of the way to the floor, and landing is a real impact
        // that would be counted as the plane's
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        lockToItsOwnZ(entity);

        int[] impacts = {0};
        var counting = entity.movement().onMovementImpact(impact -> {
            impacts[0]++;
            EntityStudio.LOGGER.info("[es] unexpected impact while held on a plane: {}", impact);
        });
        entity.setPos(entity.getX(), entity.getY(), entity.getZ() + 0.4);

        // six ticks, not twenty: GameTest sizes its barrier box to the structure and `empty` is one block, so a second
        // at full speed reaches that wall, a real impact. The correction is spent on the first tick; the rest show it
        // stays spent.
        for (int i = 0; i < 6; i++) {
            entity.movement().addInputVector(1f, 0f, 0f);
            ESGameTestHelpers.tick(entity);
        }
        counting.close();
        EntityStudio.LOGGER.info("[es] impacts while held on a plane: {}", impacts[0]);
        assertEq(helper, "being pulled back onto the plane is not hitting anything", 0, impacts[0]);
        helper.succeed();
    }

    /**
     * A script's way in, the modifier: it switches the plane on without writing the author's settings, and lets go when
     * it expires, with nothing to put back.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theModifierLocksAndThenLetsGo(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        ESGameTestHelpers.tick(entity);
        MovementComponent mover = entity.movement();
        Vector3f normal = new Vector3f(0f, 0f, 1f);
        double plane = MovementUtils.planeOffset(entity.getX(), entity.getY(), entity.getZ(), normal);

        mover.queueModifier(PlaneConstraintModifier.of(normal, plane, 0.75f));
        for (int i = 0; i < 6; i++) {
            mover.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(
                helper,
                "while it runs the body is held on the plane, off by " + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);
        assertTrue(
                helper,
                "and the author's own settings were never written",
                !mover.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane);

        // both halves must follow the modifier: driving at the plane only exercises the direction half, so a
        // constrainer reading the author's settings instead of this tick's derived ones passes everything above (that
        // mutation did, until this shove was added) and lets go of a body moved from outside
        entity.setPos(entity.getX(), entity.getY(), entity.getZ() + 0.4);
        assertTrue(helper, "it really is off the plane", Math.abs(offPlane(entity, plane)) > 0.3);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(
                helper,
                "a modifier's plane pulls it back too, off by " + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);

        for (int i = 0; i < 20; i++) {
            mover.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(
                helper,
                "and it is still not written after the modifier expired",
                false,
                mover.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane);
        assertTrue(helper, "the body is free again: it went " + offPlane(entity, plane), offPlane(entity, plane) > 0.3);
        helper.succeed();
    }
}
