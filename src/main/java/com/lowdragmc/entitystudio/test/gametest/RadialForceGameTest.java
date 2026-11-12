package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * {@link RadialForceComponent} — Unreal's {@code URadialForceComponent}: a force every tick while it is enabled,
 * and {@code Fire Impulse} for one shove, on everything within its radius; below zero it pulls.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RadialForceGameTest {

    private static final float EPS = 1e-4f;

    /** A placed prefab of one Radial Force, standing at {@code at} in the test's structure. */
    private static RadialForceComponent force(
            GameTestHelper helper, BlockPos at, Consumer<RadialForceComponent> setUp) {
        ESObject root = new ESObject("Vortex");
        RadialForceComponent force = new RadialForceComponent();
        setUp.accept(force);
        root.addComponent(force);
        Vec3 where = Vec3.atBottomCenterOf(helper.absolutePos(at));
        PrefabInstance placed = LocalPrefabs.spawn(helper.getLevel(), root, where, new Quaternionf(), null);
        return placed.root().getComponent(RadialForceComponent.class);
    }

    private static Mob still(Mob body) {
        body.setNoAi(true);
        body.setDeltaMovement(Vec3.ZERO);
        return body;
    }

    /** Its horizontal velocity along the line from {@code force} to it, blocks per tick — below zero is toward it. */
    private static double outward(RadialForceComponent force, Mob body) {
        Vec3 away = body.position().subtract(force.centre()).multiply(1, 0, 1).normalize();
        return body.getDeltaMovement().multiply(1, 0, 1).dot(away);
    }

    /** ⭐ Below zero it pulls: a tick of it is a change of velocity toward the middle worth a tick of the force. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNegativeForcePullsWhatIsInReachTowardTheMiddle(GameTestHelper helper) {
        buildFloor(helper);
        RadialForceComponent force =
                force(helper, new BlockPos(1, 2, 1), f -> f.setRadius(4f).setForceStrength(-20f));
        Mob near = still(pig(helper, new BlockPos(3, 2, 1)));
        Mob far = still(pig(helper, new BlockPos(1, 2, 7)));

        force.updateTick(0.05f);

        // -20 blocks/s/s for a twentieth of a second is a blocks/s, and Minecraft's velocity is per tick
        assertEq(
                helper,
                "the one in reach is drawn in, by a tick of the force",
                -0.05f,
                (float) outward(force, near),
                EPS);
        assertEq(
                helper,
                "the one out of reach is left alone",
                0f,
                (float) far.getDeltaMovement().horizontalDistance(),
                EPS);
        assertTrue(helper, "and its client is told at once", near.hurtMarked);
        helper.succeed();
    }

    /** Linear falloff fades it to nothing at the edge; nothing inside the inner radius is pushed at all. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void linearFalloffFadesTowardTheEdgeAndTheEyeIsStill(GameTestHelper helper) {
        buildFloor(helper);
        RadialForceComponent force = force(helper, new BlockPos(1, 2, 1), f -> f.setRadius(4f)
                .setForceStrength(-20f)
                .setFalloff(RadialForceComponent.Falloff.LINEAR)
                .setInnerRadius(1f));
        Mob half = still(pig(helper, new BlockPos(3, 2, 1)));
        Mob eye = still(pig(helper, new BlockPos(1, 2, 1)));
        eye.setPos(eye.getX() + 0.5, eye.getY(), eye.getZ());

        force.updateTick(0.05f);

        assertEq(helper, "two blocks out of four: half the force", -0.025f, (float) outward(force, half), EPS);
        assertEq(
                helper,
                "half a block from the middle, inside the eye: nothing",
                0f,
                (float) eye.getDeltaMovement().horizontalDistance(),
                EPS);
        helper.succeed();
    }

    /** {@code Fire Impulse}: one shove away from the middle, worth the impulse strength, whatever the force. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void fireImpulseShovesEverythingInReachOnce(GameTestHelper helper) {
        buildFloor(helper);
        RadialForceComponent force = force(helper, new BlockPos(1, 2, 1), f -> f.setRadius(4f)
                .setForceStrength(-20f)
                .setImpulseStrength(10f));
        Mob body = still(pig(helper, new BlockPos(3, 2, 1)));

        int reached = force.fireImpulse().size();

        assertEq(helper, "it reached the one body there", 1f, reached, EPS);
        assertEq(helper, "ten blocks a second outward is half a block a tick", 0.5f, (float) outward(force, body), EPS);
        helper.succeed();
    }

    /** The one its prefab was spawned for — the spawn's Instigator — is left alone: its caster, in a vortex's case. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itsInstigatorIsLeftAlone(GameTestHelper helper) {
        buildFloor(helper);
        Mob caster = still(pig(helper, new BlockPos(3, 2, 1)));
        Mob other = still(pig(helper, new BlockPos(1, 2, 3)));
        RadialForceComponent force =
                force(helper, new BlockPos(1, 2, 1), f -> f.setRadius(4f).setForceStrength(-20f));
        force.owner().tree().setInstigator(caster);

        force.updateTick(0.05f);

        assertEq(
                helper,
                "the caster is not moved",
                0f,
                (float) caster.getDeltaMovement().horizontalDistance(),
                EPS);
        assertTrue(helper, "and the other one is", outward(force, other) < -0.01);
        helper.succeed();
    }

    /**
     * On for as long as the component is enabled — Unreal's {@code Activate} / {@code Deactivate} is every
     * component's {@code Set Component Enabled} here. Driven by the level's own pass, not called by hand.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aForceThatIsNotEnabledPushesNothing(GameTestHelper helper) {
        buildFloor(helper);
        RadialForceComponent force =
                force(helper, new BlockPos(1, 2, 1), f -> f.setRadius(4f).setForceStrength(-20f));
        Mob body = still(pig(helper, new BlockPos(3, 2, 1)));
        force.setEnabled(false);

        // the level's own pass: a disabled component is not ticked
        helper.runAfterDelay(2, () -> {
            assertEq(
                    helper,
                    "disabled, it did not move it",
                    0f,
                    (float) body.getDeltaMovement().horizontalDistance(),
                    EPS);
            force.setEnabled(true);
            helper.runAfterDelay(2, () -> {
                assertTrue(helper, "enabled again, it pulls", outward(force, body) < -0.01);
                helper.succeed();
            });
        });
    }
}
