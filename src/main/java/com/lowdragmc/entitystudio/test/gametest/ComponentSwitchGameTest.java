package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>What switching a component off does to a real body in a real world.</b>
 *
 * <p>{@code ESComponentLifecycleTest} proves the flag propagates and the notifications arrive. What
 * it cannot reach is the thing that makes {@code enabled} dangerous: a mover is not merely a
 * component that does work, it is the reason <b>vanilla has been told to stop moving this entity</b>.
 * Switching one off without saying so leaves a body that vanilla will not move and that nothing else
 * is moving — standing still in the middle of the world, with no error anywhere.
 *
 * <p>That failure has happened four times in this project under different names, always by
 * suppressing something broad and losing a small thing with it. This is the test that says it will
 * not happen a fifth time by this route.
 *
 * <p>Both directions, because they are not equally hard: letting go is a flag, and taking the body
 * back has to undo {@code adoptProxyRoleIfNotOurs}, which only ever demotes.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ComponentSwitchGameTest {

    private ComponentSwitchGameTest() {}

    /**
     * <b>A switched-off mover hands the body back to vanilla.</b>
     *
     * <p>Asserted on {@code DrivenEntities.isDriven} rather than on some internal flag because that
     * is the single predicate every suppression asks — {@code travel}, {@code lerpTo}, the body
     * angle, the keyboard. If it says no, all four let go together, which is the only way they can
     * ever agree.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffMoverGivesTheBodyBackToVanilla(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(pig);
        assertTrue(helper, "the mover is attached and in charge", DrivenEntities.isDriven(pig));

        mover.setEnabled(false);

        assertTrue(helper, "and now nothing of ours is", !DrivenEntities.isDriven(pig));
        assertTrue(helper, "which is what every suppression asks", ESEntityRuntime.drivingMover(pig) == null);
        helper.succeed();
    }

    /**
     * <b>And vanilla really does move it again</b> — the half that a predicate cannot promise.
     *
     * <p>Two pigs, one shoved. The driven one has its mover switched off first, so the only thing
     * that could carry it is {@code LivingEntity.travel}. Compared against a plain pig rather than
     * against a number, because "it moved" and "it moved like a Minecraft entity" are different
     * claims and only the second one is worth anything.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyWhoseMoverIsOffTravelsLikeAnyOther(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig plain = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        Pig switchedOff = ESGameTestHelpers.pig(helper, new BlockPos(3, 2, 1));
        MoverPrefabs.give(switchedOff).setEnabled(false);

        double plainZ = plain.getZ();
        double offZ = switchedOff.getZ();
        for (int i = 0; i < 5; i++) {
            plain.setDeltaMovement(new Vec3(0.0, 0.0, 0.3));
            switchedOff.setDeltaMovement(new Vec3(0.0, 0.0, 0.3));
            plain.tick();
            ESGameTestHelpers.tick(switchedOff);
        }

        double plainMoved = plain.getZ() - plainZ;
        double offMoved = switchedOff.getZ() - offZ;
        assertTrue(helper, "the control moved at all (" + plainMoved + ")", plainMoved > 0.5);
        assertEq(
                helper,
                "and the one whose mover is off moved exactly as far",
                (float) plainMoved,
                (float) offMoved,
                1e-4f);
        helper.succeed();
    }

    /**
     * <b>Switching it back on takes the body back.</b>
     *
     * <p>The harder direction, and the one a "disable" feature is most likely to get wrong: letting
     * go is a flag turning false, while taking over again has to undo the demotion to proxy that
     * {@code adoptProxyRoleIfNotOurs} performed — a function that only ever demotes. The same
     * asymmetry cost this project a body frozen in place once already, through the mount flags.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchingItOnAgainTakesTheBodyBack(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(pig);

        mover.setEnabled(false);
        assertTrue(helper, "let go", !DrivenEntities.isDriven(pig));
        mover.setEnabled(true);

        assertTrue(helper, "and took it back", DrivenEntities.isDriven(pig));
        assertTrue(helper, "the same mover, not a rebuilt one", ESEntityRuntime.drivingMover(pig) == mover);
        // and it drives: a mover that is named but does not move is the failure one step later
        MoverPrefabs.walk(pig, 4f);
        double start = pig.getZ();
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(pig);
        }
        assertTrue(
                helper, "it moves the body again (" + (pig.getZ() - start) + ")", Math.abs(pig.getZ() - start) > 0.5);
        helper.succeed();
    }

    /** Switching off the <b>object</b> stops the mover on it, one level up from its own flag. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchingOffTheObjectStopsTheMoverOnIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var mover = MoverPrefabs.give(pig);

        mover.owner().setEnabled(false);

        assertTrue(helper, "its own flag is untouched", mover.isEnabled());
        assertTrue(helper, "but it is not running", !mover.isActive());
        assertTrue(helper, "so vanilla has the body", !DrivenEntities.isDriven(pig));
        helper.succeed();
    }

    /**
     * <b>A switched-off mover does not hide the one behind it.</b>
     *
     * <p>The entity-level lookup returns the first component of a type and then asks whether it is
     * running. Asked in that order it never reaches the second: a prefab whose first mover is
     * switched off looks like a prefab with no mover at all — and "no mover" is how a body gets
     * handed back to vanilla while a perfectly good mover is sitting right there wanting to drive
     * it. One disabled component, and the whole tree goes quiet.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffMoverDoesNotHideTheOneBehindIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            root.addComponent(new CharacterMovementComponent());
            ESObject spare = new ESObject("spare");
            spare.addComponent(new CharacterMovementComponent());
            root.addChild(spare);
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        var first = tree.root().getComponent(CharacterMovementComponent.class);
        var second = tree.root().findByName("spare").getComponent(CharacterMovementComponent.class);
        assertTrue(helper, "document order picks the first", ESEntityRuntime.drivingMover(pig) == first);

        first.setEnabled(false);

        assertTrue(
                helper,
                "and with it off, the second one drives — not nothing",
                ESEntityRuntime.drivingMover(pig) == second);
        assertTrue(helper, "so the body is still ours", DrivenEntities.isDriven(pig));
        helper.succeed();
    }

    // ---- teardown ----

    /**
     * <b>A despawned entity's components are told.</b>
     *
     * <p>Until {@code PrefabInstance.destroy()} there was no such call: a tree was freed by removing
     * a map entry, so a {@code PoseSourceComponent} on a despawned entity left every bone it had
     * bound pointing at a pose that would never be evaluated again. A map entry disappearing is not
     * a lifecycle, and nothing in the old shape could have noticed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void despawningTellsTheComponentsBeforeFreeingThem(GameTestHelper helper) {
        ESComponents.register(Epitaph.TYPE, Epitaph::new);
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            root.addComponent(new Epitaph());
            return root;
        });
        assertTrue(helper, "the tree built", tree != null);
        Epitaph epitaph = tree.root().getComponent(Epitaph.class);
        assertTrue(helper, "and it is running", epitaph.events.toString().equals("[enable]"));

        // ⚠️ No prune. This used to call it by hand, which meant it proved the sweep did the right
        // thing and said nothing about whether anything ever called the sweep. Removal is now driven
        // by EntityLeaveLevelEvent, synchronously — see EntityLifecycleGameTest.
        pig.discard();

        assertEq(
                helper, "stopped, then ended — in that order", "[enable, disable, destroy]", epitaph.events.toString());
        assertTrue(helper, "and the tree is gone", ESEntityRuntime.of(pig) == null);
        helper.succeed();
    }

    /**
     * Removing a mount destroys that tree and leaves the entity's others alone.
     *
     * <p>⚠️ <b>Two mounts, and it has to be two.</b> With one, removing it empties the mount list
     * entirely, and an entity that declares nothing is torn down by {@code ESLevelRuntime.tick}
     * without the per-entity reconcile ever running — so the half of the code this test is named
     * after was never reached. It was written that way, and the gap surfaced on 2026-08-26 when
     * {@code removeMountsThatAreGone} gained a fast path and every one of the 174 GameTests still
     * passed with the reconcile disabled outright.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void unmountingDestroysOnlyThatTree(GameTestHelper helper) {
        ESComponents.register(Epitaph.TYPE, Epitaph::new);
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            root.addComponent(new Epitaph());
            return root;
        });
        Epitaph epitaph = tree.root().getComponent(Epitaph.class);
        // a second mount off the same prefab, so removing the first leaves the entity carrying
        // something — which is what makes this a reconcile rather than a teardown
        IESEntity.of(pig).addESMount(new ESMount("wings", MoverPrefabs.REF, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(pig);
        var wings = ESEntityRuntime.instance(pig, "wings");
        assertTrue(helper, "the second tree was built", wings != null);
        Epitaph survivor = wings.root().getComponent(Epitaph.class);

        IESEntity.of(pig).removeESMount(MoverPrefabs.MOUNT);
        ESLevelRuntime.tick(pig);

        assertEq(helper, "the tree it was on was ended", "[enable, disable, destroy]", epitaph.events.toString());
        assertEq(helper, "and the one still mounted was not touched", "[enable]", survivor.events.toString());
        assertTrue(helper, "which is still there", ESEntityRuntime.instance(pig, "wings") != null);
        assertTrue(helper, "while the removed one is not", ESEntityRuntime.instance(pig, MoverPrefabs.MOUNT) == null);
        helper.succeed();
    }

    /** Writes down what it was told, so a test can assert the order rather than the outcome. */
    public static final class Epitaph extends ESComponent {
        static final String TYPE = "epitaph";

        final List<String> events = new ArrayList<>();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void onEnable() {
            events.add("enable");
        }

        @Override
        public void onDisable() {
            events.add("disable");
        }

        @Override
        public void onDestroy() {
            events.add("destroy");
        }
    }
}
