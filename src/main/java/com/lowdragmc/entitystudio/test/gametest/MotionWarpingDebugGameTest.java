package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageOf;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.rootMotionClip;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.warp.DistanceCondition;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.SwitchOffConditions;
import com.lowdragmc.entitystudio.core.warp.SwitchOffEffect;
import com.lowdragmc.entitystudio.core.warp.WarpListing;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReadings;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingReading;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>The debugger's motion warping reading</b> — {@link MotionWarpingReading}: the server's targets, what its
 * last pass made of each switch-off condition, and the windows of the montage the body is running, through
 * the real component, the real notify and the real mover; and {@code /es warp}, which writes the same text
 * ({@link WarpListing}), still printing what it printed.
 *
 * <p>A GameTest for the reason {@code MoverDebugGameTest} is one: the verdicts and the windows' phases are
 * what the server's mover made of its own world, which a unit test cannot stand in for.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MotionWarpingDebugGameTest {

    private static final String MONTAGE_REF = "warp_debug_m";
    private static final String TARGET = "target";

    private MotionWarpingDebugGameTest() {}

    private record Rig(Entity body, AnimationBlueprintComponent blueprint, MotionWarpingComponent warping) {}

    /** A pig facing +z with a mover, the slot blueprint and a motion warping component on its root. */
    private static Rig onAWarpingPig(GameTestHelper helper, Montage montage, Clip lunge, Consumer<ESObject> more) {
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(6, 2, 3));
        pig.setYRot(0f);
        pig.yBodyRot = 0f;
        pig.yBodyRotO = 0f;
        AnimationBlueprintComponent blueprint = giveBlueprint(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(
                        ref -> "idle".equals(ref)
                                ? constX("idle", "spine", 1f, 1f, true)
                                : lunge.name().equals(ref) ? lunge : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    root.addComponent(new CharacterMovementComponent());
                    root.addComponent(new MotionWarpingComponent());
                    more.accept(root);
                });
        blueprint.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the pig", blueprint.instance() != null);
        assertTrue(helper, "a mover drives the pig", ESEntityRuntime.drivingMover(pig) != null);
        // ⚠️ off the live tree: what the builder made is the library's template, and the body wears a copy of it
        MotionWarpingComponent warping = blueprint.owner().getComponent(MotionWarpingComponent.class);
        assertTrue(helper, "the root carries a motion warping component", warping != null);
        return new Rig(pig, blueprint, warping);
    }

    /** A one-second lunge with a warp window over the whole of it, aimed at {@link #TARGET}. */
    private static Montage lungeMontage(Clip lunge) {
        return montageOf(
                "warp_debug_lunge",
                lunge,
                NotifyEvent.state(1, 0f, 1f, 0, new MotionWarpNotify(TARGET).setWarpRotation(false)));
    }

    /**
     * ⭐ The targets as the server holds them, and what the server's last pass made of each condition —
     * Unreal's {@code TRUE}/{@code FALSE} beside each one — with a condition waiting for a target nobody has
     * set said to be waiting, not false.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingNamesTheServersTargetsAndWhatEachConditionSaid(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Rig rig = onAWarpingPig(helper, lungeMontage(lunge), lunge, root -> {});
        Entity body = rig.body();
        MotionWarpingComponent warping = rig.warping();
        assertTrue(
                helper,
                "the target was set",
                warping.addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 8, body.getY(), body.getZ() + 2));
        warping.addSwitchOffCondition(
                TARGET,
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_ROOT_MOTION,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.IGNORE_VERTICAL,
                        1.5f));
        warping.addSwitchOffCondition(
                TARGET,
                new DistanceCondition(
                        SwitchOffEffect.PAUSE_WARPING,
                        DistanceCondition.Op.GREATER_THAN,
                        DistanceCondition.Axes.IGNORE_VERTICAL,
                        4f));
        warping.addSwitchOffCondition(
                "later",
                new DistanceCondition(
                        SwitchOffEffect.CANCEL_WARPING,
                        DistanceCondition.Op.LESS_THAN,
                        DistanceCondition.Axes.ALL,
                        1f));
        frameThenTick(body);

        MotionWarpingDebugSnapshot reading = MotionWarpingReading.INSTANCE.read(warping);
        assertEq(helper, "the body's movement reads it", MotionWarpingDebugSnapshot.Use.READ, reading.use());
        assertEq(helper, "one target", 1, reading.targets().size());
        MotionWarpingDebugSnapshot.Target target = reading.targets().getFirst();
        assertEq(helper, "by its name", TARGET, target.name());
        assertEq(
                helper,
                "written as /es warp writes it",
                WarpListing.target(warping.findWarpTarget(TARGET)),
                target.text());
        assertTrue(
                helper,
                "paused by the condition that holds: " + target.text(),
                target.text().contains("[warping paused]"));

        List<SwitchOffConditions.Verdict> verdicts = reading.conditions().stream()
                .map(MotionWarpingDebugSnapshot.Condition::verdict)
                .toList();
        assertEq(
                helper,
                "eight blocks away is not within 1.5, is beyond 4, and 'later' has no target to judge",
                List.of(
                        SwitchOffConditions.Verdict.FALSE,
                        SwitchOffConditions.Verdict.TRUE,
                        SwitchOffConditions.Verdict.NOT_JUDGED),
                verdicts);
        assertEq(
                helper,
                "each on the target it sits on",
                List.of(TARGET, TARGET, "later"),
                reading.conditions().stream()
                        .map(MotionWarpingDebugSnapshot.Condition::target)
                        .toList());
        assertTrue(
                helper,
                "and says what it measures: " + reading.conditions().getFirst().text(),
                reading.conditions().getFirst().text().startsWith("distance < 1.5"));
        assertEq(helper, "no montage, no windows", 0, reading.plays().size());
        helper.succeed();
    }

    /**
     * ⭐ The windows of the montage the body is running, with the phase of the one the playhead is in and where
     * the playhead is; the reading survives the wire; and {@code /es warp} prints what it always printed.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReadingFollowsTheWindowsAndTheCommandStillSaysTheSame(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = lungeMontage(lunge);
        Rig rig = onAWarpingPig(helper, montage, lunge, root -> {});
        Entity body = rig.body();
        MotionWarpingComponent warping = rig.warping();
        warping.addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 8, body.getY(), body.getZ() + 2);
        assertTrue(
                helper, "the montage started", rig.blueprint().montages().play(montage, MONTAGE_REF, 1f, 0f, true) > 0);
        for (int i = 0; i < 5; i++) {
            frameThenTick(body);
        }

        MotionWarpingDebugSnapshot reading = MotionWarpingReading.INSTANCE.read(warping);
        assertEq(helper, "one montage move", 1, reading.plays().size());
        MotionWarpingDebugSnapshot.Play play = reading.plays().getFirst();
        assertEq(helper, "by the reference it was played under", MONTAGE_REF, play.montage());
        assertTrue(
                helper,
                "its playhead is inside the lunge: " + play.position(),
                play.position() > 0f && play.position() < 1f);
        assertEq(helper, "one window", 1, play.windows().size());
        MotionWarpingDebugSnapshot.Window window = play.windows().getFirst();
        assertEq(helper, "written as /es warp writes it", "#0 skew warp [0.00, 1.00)", window.text());
        assertEq(helper, "landing on the target", TARGET, window.target());
        assertEq(helper, "warping now", RootMotionModifier.Phase.ACTIVE, window.phase());
        assertTrue(helper, "with its state: " + window.state(), window.state().startsWith("ACTIVE"));

        // the wire: what the client gets is what was read, and the reading is one the server takes
        RegistryFriendlyByteBuf buffer =
                new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        MotionWarpingReading.INSTANCE.codec().encode(buffer, reading);
        assertEq(
                helper,
                "the whole reading came back",
                reading,
                MotionWarpingReading.INSTANCE.codec().decode(buffer));
        assertEq(helper, "and nothing was left in the buffer", 0, buffer.readableBytes());
        assertTrue(
                helper,
                "registered for every motion warping component",
                ComponentReadings.forClass(MotionWarpingComponent.class).contains(MotionWarpingReading.INSTANCE));

        // /es warp, assembled the way it was before the listing moved to WarpListing
        MovementComponent mover = ESEntityRuntime.drivingMover(body);
        StringBuilder before = new StringBuilder(
                        "#" + body.getId() + " " + body.getName().getString())
                .append(" targets ")
                .append(warping.warpTargets());
        if (!warping.switchOffConditions().isEmpty()) {
            before.append(" conditions ").append(warping.switchOffConditions());
        }
        for (var move : mover.state().layered.moves()) {
            if (move instanceof MontageRootMotionMove montageMove) {
                before.append(' ').append(montageMove.warping());
            }
        }
        List<String> said = warpCommand(helper, body);
        assertEq(helper, "/es warp still prints what it printed", List.of(before.toString()), said);
        assertTrue(
                helper,
                "and names the window open on it: " + said,
                said.getFirst().contains("#0 skew warp [0.00, 1.00) ACTIVE"));
        helper.succeed();
    }

    /**
     * A body wearing two warping components moves by one; the other is never read, and its reading says so —
     * where the mover's one warning about it ({@code MovementComponent.warnIfSeveralWarpComponents}) can be seen.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSecondWarpingComponentIsSaidNeverToBeRead(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Rig rig = onAWarpingPig(helper, lungeMontage(lunge), lunge, root -> {
            ESObject weapon = new ESObject("weapon");
            weapon.addComponent(new MotionWarpingComponent());
            root.addChild(weapon);
        });
        frameThenTick(rig.body());
        List<MotionWarpingComponent> all = new ArrayList<>();
        rig.blueprint().owner().getComponentsInChildren(MotionWarpingComponent.class, all);
        assertEq(helper, "the body wears two", 2, all.size());
        MotionWarpingComponent second = all.get(0) == rig.warping() ? all.get(1) : all.get(0);
        assertTrue(
                helper,
                "the root's is the one the body's movement reads",
                MotionWarpings.of(rig.body()) == rig.warping());
        assertEq(
                helper,
                "which says it is read",
                MotionWarpingDebugSnapshot.Use.READ,
                MotionWarpingReading.INSTANCE.read(rig.warping()).use());
        MotionWarpingDebugSnapshot other = MotionWarpingReading.INSTANCE.read(second);
        assertEq(helper, "the weapon's is not", MotionWarpingDebugSnapshot.Use.ANOTHER_WINS, other.use());
        assertEq(
                helper,
                "and names where the one that is sits",
                rig.warping().owner().name(),
                other.other());
        helper.succeed();
    }

    /**
     * ⭐ <b>Which one is read is the mover's answer</b>, not a fresh find: the mover remembers the one it paired with,
     * and with the root's switched off and back on it goes on reading the weapon's while a find would name the
     * root's again. The reading asked the find, and called the root's read and the weapon's ignored — the opposite
     * of what moved the body, on the panel opened to find out why a lunge did not warp.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theReadOneIsTheOneTheMoverRemembers(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Rig rig = onAWarpingPig(helper, lungeMontage(lunge), lunge, root -> {
            ESObject weapon = new ESObject("weapon");
            weapon.addComponent(new MotionWarpingComponent());
            root.addChild(weapon);
        });
        frameThenTick(rig.body());
        List<MotionWarpingComponent> all = new ArrayList<>();
        rig.blueprint().owner().getComponentsInChildren(MotionWarpingComponent.class, all);
        MotionWarpingComponent weapons = all.get(0) == rig.warping() ? all.get(1) : all.get(0);

        rig.warping().setEnabled(false);
        frameThenTick(rig.body());
        rig.warping().setEnabled(true);
        frameThenTick(rig.body());
        MovementComponent mover = ESEntityRuntime.drivingMover(rig.body());
        assertTrue(helper, "the mover went on to the weapon's and stayed", mover.warpSource() == weapons);
        assertEq(
                helper,
                "⭐ so the weapon's is the one read",
                MotionWarpingDebugSnapshot.Use.READ,
                MotionWarpingReading.INSTANCE.read(weapons).use());
        assertEq(
                helper,
                "and the root's, switched back on, is not",
                MotionWarpingDebugSnapshot.Use.ANOTHER_WINS,
                MotionWarpingReading.INSTANCE.read(rig.warping()).use());
        helper.succeed();
    }

    /** Runs {@code /es warp} on the body as an operator would, and keeps what it said. */
    private static List<String> warpCommand(GameTestHelper helper, Entity body) {
        List<String> said = new ArrayList<>();
        CommandSource listener = new CommandSource() {
            @Override
            public void sendSystemMessage(Component component) {
                said.add(component.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        var server = helper.getLevel().getServer();
        var source = server.createCommandSourceStack().withSource(listener).withLevel(helper.getLevel());
        server.getCommands().performPrefixedCommand(source, "es warp " + body.getStringUUID());
        return said;
    }
}
