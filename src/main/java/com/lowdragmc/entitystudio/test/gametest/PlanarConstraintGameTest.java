package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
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

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>A body locked to a plane, in a world that keeps trying to move it off one</b> — Unreal's
 * {@code bConstrainToPlane}, end to end.
 *
 * <p>⚠️ The tests that matter here are the ones where something <b>other than the solver</b> moves
 * the body. The direction half of the constraint is arithmetic and {@code PlanarConstraintTest}
 * covers it; what only a real world can show is that a shove, a teleport or vanilla's own collision
 * resolution does not quietly walk a constrained body off its rail over a few seconds.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlanarConstraintGameTest {

    private PlanarConstraintGameTest() {
    }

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
        mover.settings().get(PlanarConstraintSettings.TYPE).planeConstraintNormal.set(0f, 0f, 1f);
        mover.settings().get(PlanarConstraintSettings.TYPE).planeConstraintOffset = entity.getZ();
        return entity.getZ();
    }

    /**
     * How far off its plane the body is, in blocks.
     *
     * <p>⚠️⚠️⚠️ <b>Asserted on the distance, never on the coordinate.</b> GameTest places its
     * structures wherever it likes — this suite has run at Z = 10,875,603 — and comparing two
     * coordinates that large through a float assertion measures float resolution rather than
     * anything about movement. Every assertion in the first version of this file failed that way,
     * by almost exactly half a block, which is one float step out there.
     */
    private static double offPlane(StudioEntity entity, double plane) {
        return entity.getZ() - plane;
    }

    /**
     * ⭐⭐⭐ <b>Driving straight at the plane gets nowhere.</b>
     *
     * <p>A body asked to walk along the constrained axis stays where it is on that axis, and is
     * still free on the others — which is the difference between a constraint and a freeze.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aConstrainedBodyCannotBeWalkedOffItsPlane(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        ESGameTestHelpers.tick(entity);
        double plane = lockToItsOwnZ(entity);
        double x = entity.getX();

        for (int i = 0; i < 20; i++) {
            entity.movement().addInputVector(0.6f, 0f, 0.8f);   // mostly across the plane
            ESGameTestHelpers.tick(entity);
        }

        EntityStudio.LOGGER.info("[es] constrained body moved x {} off-plane {}",
                entity.getX() - x, offPlane(entity, plane));
        assertTrue(helper, "it has not left the plane, off by " + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);
        assertTrue(helper, "and it did travel along it, so this is a constraint and not a freeze",
                Math.abs(entity.getX() - x) > 0.3);
        assertEq(helper, "with no velocity banked on the locked axis", 0f,
                entity.movement().state().velocity.z, EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Shoved off it, the body comes back.</b>
     *
     * <p>This is the half the solver cannot do. The body is moved off its plane by something that
     * never went through a proposal — exactly what vanilla's collision, a boat, a piston or another
     * entity's push does — and nothing in the solver would ever notice.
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
        assertTrue(helper, "and it is back on it, off by " + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);
        helper.succeed();
    }

    /**
     * ⚠️ And being pulled back is <b>not</b> reported as hitting something.
     *
     * <p>The recorder measures what the world refused against what was attempted, and the
     * correction changes what is attempted — so with the two wrappers nested the wrong way round,
     * every tick of a constrained body would raise a phantom impact. Driven along the plane, into
     * nothing, for a second.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void beingHeldOnThePlaneIsNotAnImpact(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        // ⚠️ Settled FIRST. A freshly spawned body falls the last of the way to the floor, and the
        // tick it lands on is a real impact — the first version of this counted that one and read
        // "the plane raised an impact", which was a true count about the wrong event.
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(entity);
        }
        lockToItsOwnZ(entity);

        int[] impacts = {0};
        com.lowdragmc.entitystudio.runtime.movement.ImpactReceiver counter = impact -> {
            impacts[0]++;
            EntityStudio.LOGGER.info("[es] unexpected impact while held on a plane: {}", impact);
        };
        entity.movement().owner().addComponent(new CountingImpacts(counter));
        entity.setPos(entity.getX(), entity.getY(), entity.getZ() + 0.4);

        // ⚠️ SIX ticks, not twenty. GameTest sizes its barrier box to the structure and `empty` is
        // one block, so a body walked at full speed for a second reaches that wall — and hits it,
        // which is a real impact and exactly what this test must not be measuring. The correction
        // is spent on the first tick anyway; the rest is only here to show it stays spent.
        for (int i = 0; i < 6; i++) {
            entity.movement().addInputVector(1f, 0f, 0f);
            ESGameTestHelpers.tick(entity);
        }
        EntityStudio.LOGGER.info("[es] impacts while held on a plane: {}", impacts[0]);
        assertEq(helper, "being pulled back onto the plane is not hitting anything", 0, impacts[0]);
        helper.succeed();
    }

    /** A component that does nothing but count the impacts the tree is told about. */
    private static final class CountingImpacts
            extends com.lowdragmc.entitystudio.runtime.prefab.ESComponent
            implements com.lowdragmc.entitystudio.runtime.movement.ImpactReceiver {

        private final com.lowdragmc.entitystudio.runtime.movement.ImpactReceiver sink;

        private CountingImpacts(com.lowdragmc.entitystudio.runtime.movement.ImpactReceiver sink) {
            this.sink = sink;
        }

        @Override
        public String type() {
            return "estest_impact_counter";
        }

        @Override
        public void onMovementImpact(
                com.lowdragmc.entitystudio.runtime.movement.MovementImpact impact) {
            sink.onMovementImpact(impact);
        }
    }

    /**
     * ⭐ <b>A script's way in: the modifier.</b> It switches the plane on without writing the
     * author's settings, and lets go of it when it expires — with nothing to put back.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theModifierLocksAndThenLetsGo(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        ESGameTestHelpers.tick(entity);
        MovementComponent mover = entity.movement();
        Vector3f normal = new Vector3f(0f, 0f, 1f);
        double plane = com.lowdragmc.entitystudio.core.movement.MovementUtils.planeOffset(
                entity.getX(), entity.getY(), entity.getZ(), normal);

        mover.queueModifier(PlaneConstraintModifier.of(normal, plane, 0.75f));
        for (int i = 0; i < 6; i++) {
            mover.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "while it runs the body is held on the plane, off by "
                        + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);
        assertTrue(helper, "and the author's own settings were never written",
                !mover.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane);

        // ⚠️⚠️⚠️ BOTH halves have to follow the modifier, not just the one the solver reads. Driving
        // at the plane only exercises the direction half — a constrainer that read the author's
        // settings instead of this tick's derived ones would still pass everything above, and let
        // go of a body the moment anything moved it from outside. That mutation survived until this
        // shove was added.
        entity.setPos(entity.getX(), entity.getY(), entity.getZ() + 0.4);
        assertTrue(helper, "it really is off the plane", Math.abs(offPlane(entity, plane)) > 0.3);
        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(entity);
        }
        assertTrue(helper, "a modifier's plane pulls it back too, off by " + offPlane(entity, plane),
                Math.abs(offPlane(entity, plane)) < 1e-3);

        for (int i = 0; i < 20; i++) {
            mover.addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(entity);
        }
        assertEq(helper, "and it is still not written after the modifier expired", false,
                mover.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane);
        assertTrue(helper, "the body is free again: it went " + offPlane(entity, plane),
                offPlane(entity, plane) > 0.3);
        helper.succeed();
    }
}
