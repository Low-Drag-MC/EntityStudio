package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.rootMotionClip;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.MontageMoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * A montage's root motion on an entity that has a mover (doc 24 §4.4): the travel becomes a
 * {@link MontageRootMotionMove} in the mover's state and carries the <b>entity</b>, and the mesh
 * does not also walk off inside its prefab. Where the P4 test ({@code MontageGameTest}) moved the
 * tree's transform, this moves the body.
 */
@GameTestHolder(EntityStudio.MODID)
public class MontageMoverGameTest {

    private static final String MONTAGE_REF = "lunge_m";

    /** The prediction key an owner's play was made under — its RPC and its travel's request both carry it. */
    private static final int KEY = 42;

    /** The blend-out a cut asks for, seconds — what the travel fades over. */
    private static final float FADE = 0.25f;

    /** {@code SequencePlayer(idle) → Slot(DefaultSlot) → Output}: the shape a montage needs. */
    private static AnimationBlueprint slotBlueprint() {
        return montageSlotBlueprint("idle");
    }

    /** A 1 s clip whose root travels four blocks along the model's +x. */
    private static Clip lunge() {
        return rootMotionClip("lunge", 4f);
    }

    private static net.minecraft.world.entity.Entity pigOf;

    /** A 1 s clip whose root travels four blocks along the model's −x — the lunge's opposite. */
    private static Clip retreat() {
        return rootMotionClip("retreat", -4f);
    }

    /**
     * A 1 s clip that lunges four blocks out and comes all the way back, in <b>one</b> segment.
     *
     * <p>⚠️ One segment and one section on purpose: a dodge that steps back at the end does it
     * inside its own clip, not in a separate section, so the section clamp — which is what stops a
     * move walking into the <i>next</i> stage's opening — has nothing to say about it. This is the
     * shape a player described as "翻滚完会往回闪现一小段".
     */
    private static Clip outAndBack(String name, float dx) {
        var travel = new com.lowdragmc.entitystudio.core.clip.Track(
                "root",
                com.lowdragmc.entitystudio.core.clip.TrackPath.TRANSLATION,
                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                new float[] {0f, 0.5f, 1f},
                new float[] {0f, 0f, 0f, dx, 0f, 0f, 0f, 0f, 0f});
        return new Clip(
                        name,
                        1f,
                        false,
                        new com.lowdragmc.entitystudio.core.clip.Track[0],
                        Clip.NO_NOTIFIES,
                        new com.lowdragmc.entitystudio.core.clip.RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    /** Two sections, a lunge then a retreat, not linked: what a dodge with a forward and a back section is. */
    private static Montage lungeThenRetreat(Clip lunge, Clip retreat) {
        return new Montage(
                "lunge_then_retreat",
                Montage.DEFAULT_GROUP,
                java.util.List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT,
                        java.util.List.of(
                                new com.lowdragmc.entitystudio.core.montage.MontageSegment(lunge.name(), 0f, 1f),
                                new com.lowdragmc.entitystudio.core.montage.MontageSegment(retreat.name(), 1f, 1f)))),
                java.util.List.of(
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("F", 0f),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("B", 1f)),
                ESGameTestHelpers.noBlend(),
                ESGameTestHelpers.noBlend(),
                -1f,
                true,
                "",
                0,
                new com.lowdragmc.entitystudio.core.notify.NotifyEvent[0]);
    }

    /** A pig whose body carries both a mover and the slot blueprint, on one tree. */
    private static AnimationBlueprintComponent onAMovingPig(GameTestHelper helper, Clip lunge, Montage montage) {
        return onAMovingPig(helper, montage, lunge);
    }

    /** The same, over every clip the montage's segments name. */
    private static AnimationBlueprintComponent onAMovingPig(GameTestHelper helper, Montage montage, Clip... clips) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(3, 2, 3));
        // face +z, so "the model's +x" has one unambiguous world direction to check against
        pig.setYRot(0f);
        if (pig instanceof net.minecraft.world.entity.LivingEntity living) {
            living.yBodyRot = 0f;
            living.yBodyRotO = 0f;
        }
        var component = giveBlueprint(
                pig,
                slotBlueprint(),
                clipLibrary(
                        ref -> {
                            if ("idle".equals(ref)) {
                                return constX("idle", "spine", 1f, 1f, true);
                            }
                            for (Clip clip : clips) {
                                if (clip.name().equals(ref)) {
                                    return clip;
                                }
                            }
                            return null;
                        },
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> root.addComponent(new CharacterMovementComponent()));
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the entity", component.instance() != null);
        assertTrue(helper, "the entity's mover is on the same tree", ESEntityRuntime.mover(pig) != null);
        pigOf = pig;
        return component;
    }

    /**
     * The whole lunge, carried by the mover: four blocks in the direction the body faces, the
     * transform untouched, and the move gone once the montage has nothing left to give.
     *
     * <p>The test driver runs a 1/60 s frame and a 1/20 s tick per call, so the move (ticks)
     * outpaces the montage (frames) — which is fine: the move is a function of its own elapsed
     * time by design, and what is asserted is the travel it produced.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontagesRootMotionCarriesTheBodyThroughItsMover(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        var owner = component.owner();
        float localBefore = owner.transform().localPosition().x;
        double x0 = pigOf.getX();
        double z0 = pigOf.getZ();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        assertEq(
                helper,
                "a root-motion move was queued on the mover",
                1,
                mover.state().layered.size());
        assertTrue(
                helper,
                "and it is the montage's",
                mover.state().layered.moves().getFirst() instanceof MontageRootMotionMove);

        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf);
        }
        // ten ticks = half a second of a four-block-per-second lunge, pointing where the body faces
        double dx = pigOf.getX() - x0;
        double dz = pigOf.getZ() - z0;
        // ⚠️ Where it went, not just how far. A magnitude is the one thing this test could measure
        // that MontageRootMotionMoveTest cannot — whether the yaw the move is handed is the BODY's
        // — and it is exactly what a magnitude throws away: a lunge in any direction is 2 blocks.
        // Facing +z (yaw 0), the model's +x points along the world's −x.
        assertEq(
                helper,
                "half a second of a four-block-per-second lunge, along −x because the body faces +z",
                -2f,
                (float) dx,
                0.25f);
        assertEq(helper, "and nothing sideways", 0f, (float) dz, 0.2f);
        assertEq(
                helper,
                "the mesh did not also walk off inside its prefab",
                localBefore,
                owner.transform().localPosition().x,
                1e-4f);

        for (int i = 0; i < 12; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "the whole lunge, and no more", -4f, (float) (pigOf.getX() - x0), 0.3f);
        // ⚠️ This montage has auto blend-out off, so it PARKS at its end rather than ending — the
        // bridge's cancel never runs here. What empties the group is the move's own duration, and
        // that is what this line proves. The bridge's cancel has its own test below.
        assertTrue(
                helper,
                "the montage is parked at its end, not ended",
                !component.montages().instances().isEmpty());
        assertTrue(
                helper,
                "and the move expired on its own duration",
                mover.state().layered.isEmpty());
        assertTrue(
                helper,
                "and the body stopped rather than sliding on: " + mover.state().horizontalSpeed(),
                mover.state().horizontalSpeed() < 0.5f);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A clip played as a montage carries the body through its mover too</b> — the move finds the montage by its
     * reference, as it finds any, and the library makes it of the clip (doc 33 §37.9): half a play of a four-block
     * lunge is two blocks, and the move is gone once it has carried all of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClipPlayedAsAMontageCarriesTheBodyThroughItsMover(GameTestHelper helper) {
        Clip lunge = lunge();
        var component = onAMovingPig(helper, lunge, ESGameTestHelpers.montageOf("unplayed", lunge));
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();
        com.lowdragmc.entitystudio.core.montage.DynamicMontage recipe =
                new com.lowdragmc.entitystudio.core.montage.DynamicMontage(
                        lunge.name(), MontageSlotTrack.DEFAULT_SLOT, 0f, 0f, 0.5f);
        Montage montage = component
                .owner()
                .tree()
                .assets()
                .get(com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.MONTAGE, recipe.ref());
        assertTrue(helper, "the library made it of the clip", montage != null);
        int id = component.montages().play(montage, recipe.ref(), 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        assertTrue(
                helper,
                "⭐ a root-motion move was queued on the mover for it",
                mover.state().layered.size() == 1
                        && mover.state().layered.moves().getFirst() instanceof MontageRootMotionMove);
        for (int i = 0; i < 20; i++) {
            frameThenTick(pigOf);
        }
        // facing +z, the model's +x points along the world's −x
        assertEq(helper, "⭐ half a play of a four-block lunge: two blocks", -2f, (float) (pigOf.getX() - x0), 0.3f);
        assertTrue(
                helper,
                "and the move gone once it has carried it all",
                mover.state().layered.isEmpty());
        helper.succeed();
    }

    /**
     * A montage ends where its section chain ends, not where its asset does — and its move has to
     * go with it. Four unlinked one-second sections over four lunges, the example's dodge in
     * miniature: the first plays out at a second and the montage ends, while the move's own
     * duration — the asset's four seconds — has three to run. Left to expire on that, it played the
     * other sections' travel into a body nobody was steering: a player's forward roll was followed
     * by a backward, a left and a right one on their own (reported from a real session).
     *
     * <p>The driver advances the montage a sixtieth per call and the move a twentieth, so the
     * move's clock runs three times faster than the montage's: at the montage's end the move has
     * used about three of its four seconds — still running, which is what makes the leftover
     * observable here at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageEndingBeforeItsAssetTakesItsMoveWithIt(GameTestHelper helper) {
        Clip lunge = lunge();
        java.util.List<com.lowdragmc.entitystudio.core.montage.MontageSegment> segments = new java.util.ArrayList<>();
        java.util.List<com.lowdragmc.entitystudio.core.montage.MontageSection> sections = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            segments.add(new com.lowdragmc.entitystudio.core.montage.MontageSegment(lunge.name(), i, 1f));
            sections.add(new com.lowdragmc.entitystudio.core.montage.MontageSection("S" + i, i));
        }
        Montage montage = new Montage(
                "four_lunges",
                Montage.DEFAULT_GROUP,
                java.util.List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                ESGameTestHelpers.noBlend(),
                new com.lowdragmc.entitystudio.core.montage.MontageBlend(
                        0.1f, com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new com.lowdragmc.entitystudio.core.notify.NotifyEvent[0]);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        assertTrue(
                helper,
                "and queued its move",
                mover.state().layered.moves().stream().anyMatch(m -> m instanceof MontageRootMotionMove));
        int calls = 0;
        while (!component.montages().instances().isEmpty() && calls < 120) {
            frameThenTick(pigOf);
            calls++;
        }
        assertTrue(
                helper,
                "the first section ran out and the montage ended on its own, after " + calls + " calls",
                calls < 120);
        assertTrue(
                helper,
                "the move went with it rather than living on the asset's length: "
                        + mover.state().layered.moves(),
                mover.state().layered.moves().stream().noneMatch(m -> m instanceof MontageRootMotionMove));
        double whenItEnded = pigOf.getX() - x0;
        for (int i = 0; i < 30; i++) {
            frameThenTick(pigOf);
        }
        assertEq(
                helper,
                "and the body stayed where the first section left it: the other sections' travel was not played into it",
                (float) whenItEnded,
                (float) (pigOf.getX() - x0),
                0.3f);
        helper.succeed();
    }

    /** Stopping the montage early takes the move with it — the body does not keep lunging. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void stoppingTheMontageEndsItsMove(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        for (int i = 0; i < 4; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "the move is running", 1, mover.state().layered.size());
        component.montages().stop(0f, montage);
        frameThenTick(pigOf); // the stop terminates on the next advance, whose join fires Ended
        assertTrue(
                helper, "the montage is gone", component.montages().instances().isEmpty());
        assertTrue(helper, "and so is its move", mover.state().layered.isEmpty());
        helper.succeed();
    }

    /**
     * <b>A jump and a stop before one advance: the stop wins</b>, whichever the montage reports first. Its events are
     * queued and flushed blend-outs first, so the bridge hears the cut and then the section change — and re-anchoring
     * on that put the jumped-to section's travel back on a montage already blending out. Unreal's stopped instance
     * stops being the one root motion comes from at once ({@code AnimInstance.cpp:3722-3723}). Measured on the snow
     * sword's block (2026-10-03): let go, it jumps to its lowering, which steps back, and walking stops it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJumpAndAStopBeforeOneAdvanceCarryNothing(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        for (int i = 0; i < 4; i++) {
            frameThenTick(pigOf);
        }
        assertEq(
                helper,
                "the lunge is carrying the body",
                1,
                mover.state().layered.size());

        // to the retreat, and cut, in one frame — with a blend-out long enough to outlast a few ticks
        assertTrue(helper, "it jumped", component.montages().jumpToSection("B", montage));
        component.montages().stop(0.3f, montage);
        double x0 = pigOf.getX();
        frameThenTick(pigOf);
        assertTrue(
                helper,
                "the montage is still blending out",
                !component.montages().instances().isEmpty());
        // the lunge's, cut, may still be leaving through the group's flush; one anchored at the retreat may not exist
        assertTrue(
                helper,
                "nothing was re-anchored at the section it jumped to: "
                        + mover.state().layered.moves(),
                mover.state().layered.moves().stream()
                        .noneMatch(m -> m instanceof MontageRootMotionMove move && move.startPosition >= 1f));
        for (int i = 0; i < 3; i++) {
            frameThenTick(pigOf);
        }
        assertTrue(
                helper,
                "and none of its travel is left, the montage still blending out: "
                        + mover.state().layered.moves(),
                !component.montages().instances().isEmpty()
                        && mover.state().layered.moves().stream().noneMatch(m -> m instanceof MontageRootMotionMove));
        // Facing +z, the retreat goes world +x. (The lunge's own last tick, −x, is the cut's and not this test's.)
        double back = pigOf.getX() - x0;
        assertTrue(helper, "the body was not carried back by the section it jumped to: " + back, back < 0.05);
        helper.succeed();
    }

    /**
     * A play that starts at the second section carries THAT section's travel. The move is anchored
     * where the play starts; a play that began at the first section for one instant and jumped
     * carried the first section's travel — a dodge started at its backward section lunged forward,
     * and a second later was dragged back by the section it was actually playing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayStartedAtALaterSectionCarriesThatSectionsTravel(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, montage.sectionStart(1), true);
        assertTrue(helper, "the montage started", id > 0);
        MontageRootMotionMove move = (MontageRootMotionMove) mover.state().layered.moves().stream()
                .filter(m -> m instanceof MontageRootMotionMove)
                .findFirst()
                .orElse(null);
        assertTrue(helper, "and queued its move", move != null);
        assertEq(helper, "anchored at the section it started in, not at 0", 1f, move.startPosition, 1e-4f);
        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf);
        }
        // Facing +z (yaw 0), the model's +x points along the world's −x: the retreat goes world +x.
        double moved = pigOf.getX() - x0;
        assertTrue(helper, "half a second in, the body went the retreat's way: " + moved, moved > 1.0);
        helper.succeed();
    }

    /**
     * A section jump re-anchors the move at the playhead's new position — a combo's next stage
     * lunges when the mesh does, not a second later when the linear move happens to reach it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSectionJumpReAnchorsTheMoveWhereThePlayheadWent(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();

        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        for (int i = 0; i < 4; i++) {
            frameThenTick(pigOf);
        }
        // Facing +z (yaw 0), the model's +x points along the world's −x: the lunge goes world −x.
        double atJump = pigOf.getX() - x0;
        assertTrue(helper, "the lunge carried the body forward first: " + atJump, atJump < -0.5);
        assertTrue(helper, "the jump", component.montages().jumpToSection("B", montage));
        // the section change is dispatched with the next advance; the tick after that runs the new move
        frameThenTick(pigOf);
        MontageRootMotionMove move = (MontageRootMotionMove) mover.state().layered.moves().stream()
                .filter(m -> m instanceof MontageRootMotionMove)
                .findFirst()
                .orElse(null);
        assertTrue(helper, "one move, re-anchored: " + mover.state().layered.moves(), move != null);
        assertEq(helper, "at the retreat's start", 1f, move.startPosition, 0.1f);
        double beforeRetreat = pigOf.getX() - x0;
        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf);
        }
        double retreated = (pigOf.getX() - x0) - beforeRetreat;
        assertTrue(helper, "and from then on the body went the retreat's way, at once: " + retreated, retreated > 1.0);
        helper.succeed();
    }

    /**
     * <b>Changing the play rate re-anchors the move at the new rate.</b>
     *
     * <p>⚠️⚠️ The last of the three ways the travel and the playhead can come apart, and the one
     * nothing covered: the move reads {@code startPosition + elapsed × rate}, so a rate written onto
     * the instance and not onto the move is an animation at half speed carrying a body at full
     * speed. The other two — a section jumped to, and a section running out — are the tests above
     * and {@link MontageRootMotionMove}'s own section clamp.
     *
     * <p>⚠️ Unreal does neither: {@code Montage_SetPlayRate} broadcasts nothing and Mover's
     * {@code FMoverAnimMontageState.PlayRate} is written once when the montage is played.
     *
     * <p>Measured as travel rather than as a field, because the field being right is not the claim:
     * half the rate has to move the body half as far over the same ticks.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayRateChangeReAnchorsTheMoveAtTheNewRate(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();

        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        for (int i = 0; i < 4; i++) {
            frameThenTick(pigOf);
        }
        // Facing +z (yaw 0), the model's +x points along the world's −x: the lunge goes world −x.
        double atFullRate = x0 - pigOf.getX();
        assertTrue(helper, "the lunge carried the body at full rate first: " + atFullRate, atFullRate > 0.5);

        assertTrue(helper, "the rate was set", component.montages().setPlayRate(0.25f, montage));
        MontageRootMotionMove move = (MontageRootMotionMove) mover.state().layered.moves().stream()
                .filter(m -> m instanceof MontageRootMotionMove)
                .findFirst()
                .orElse(null);
        assertTrue(helper, "one move, re-anchored: " + mover.state().layered.moves(), move != null);
        assertEq(helper, "carrying the new rate", 0.25f, move.playRate, 1e-4f);
        // ⚠️ And anchored where the playhead IS. A move that kept the old anchor and only took the
        // new rate would read the montage from the beginning again at a quarter speed.
        assertTrue(
                helper,
                "and anchored at the playhead, not back at 0: " + move.startPosition,
                move.startPosition > 0.05f);

        double beforeSlow = pigOf.getX();
        for (int i = 0; i < 4; i++) {
            frameThenTick(pigOf);
        }
        double atQuarterRate = beforeSlow - pigOf.getX();
        // a quarter of the rate over the same ticks: a quarter of the ground, within a tick's worth
        assertTrue(
                helper,
                "and then it travelled about a quarter as far: " + atFullRate + " then " + atQuarterRate,
                atQuarterRate < atFullRate * 0.5 && atQuarterRate > 0.0);
        helper.succeed();
    }

    /**
     * <b>A montage START asked for on a tick survives a CANCEL asked for on the same one.</b>
     *
     * <p>⚠️⚠️⚠️ One request carries at most one montage decision, so two in a tick have to resolve,
     * and last-writer-wins was chosen because the sequence anyone thought about is CANCEL then START
     * — a montage interrupted by the next one's play — where the START cancels first anyway. The
     * reverse sequence exists and nothing covered it: a montage cut short by its own <b>cancel
     * window</b> reports that it ended <i>after</i> the montage that cut it has already started, so
     * the new travel went in and the old montage's exit wiped it.
     *
     * <p>What that costs is not a montage, it is the travel. The owner had the body carried and the
     * server did not, so the server's walking mode turned the player's held key into movement the
     * owner never made and the correction pushed it onto them. Reported from a held direction, a dodge
     * and a mashed attack: hold a direction so the dodge is cut by its cancel window, and mash
     * so an attack lands on that exact tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageStartSurvivesACancelAskedForOnTheSameTick(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        // ⚠️ A mover that rides its own request stream AND has something producing input: those are
        // both halves of what requestMontageMove answers for, and the shape a driving player has.
        // Without the producer it declines and the caller queues the move itself — a different code
        // path, and the one this test is not about.
        component.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS);

        assertTrue(
                helper,
                "the stream took the start",
                mover.requestMontageMove(MontageMoveIntentBlock.START, MONTAGE_REF, 0f, 1f));
        assertTrue(
                helper,
                "and it took the cancel that arrived after it",
                mover.requestMontageMove(MontageMoveIntentBlock.CANCEL, "", 0f, 1f));
        tick(pigOf);
        assertTrue(
                helper,
                "the travel the START asked for is carrying the body: "
                        + mover.state().layered.moves(),
                montageMove(mover) != null);

        // ⚠️ and a CANCEL on a tick of its own still ends it — the rule is about one tick, not
        // about cancels being ignored
        assertTrue(helper, "a cancel of its own", mover.requestMontageMove(MontageMoveIntentBlock.CANCEL, "", 0f, 1f));
        tick(pigOf);
        assertTrue(helper, "which ended it", montageMove(mover) == null);
        helper.succeed();
    }

    /**
     * <b>…unless the CANCEL is for the very play that START names</b> — the same reference under the
     * same key: the play was started or re-anchored and then cut before one gather. Measured on the
     * snow sword's block (2026-10-03): let go, it jumps to its lowering — a re-anchor — and the walk
     * out stops it before the next tick; the START won, and the lowering's step back carried a body
     * already walking for the length of the blend-out. Unreal's stopped instance stops being the one
     * root motion comes from at once ({@code AnimInstance.cpp:3722-3723}).
     *
     * <p>⚠️ And then nothing of a montage's carries the body, the travel running before the START
     * included: a START cut at once is no START, and what it would have replaced is not spared by it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelOfThePlayAStartOnTheSameTickNamesWins(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        component.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS);

        assertTrue(
                helper,
                "the stream took a start",
                mover.requestMontageMove(MontageMoveIntentBlock.START, MONTAGE_REF, 0f, 1f, 0f, 5));
        tick(pigOf);
        assertTrue(helper, "which carries the body", montageMove(mover) != null);

        // re-anchored under its own key, and cut before the gather
        mover.requestMontageMove(MontageMoveIntentBlock.START, MONTAGE_REF, 1f, 1f, 0f, 5);
        mover.requestMontageMove(MontageMoveIntentBlock.CANCEL, MONTAGE_REF, 0f, 1f, 0f, 5);
        tick(pigOf);
        assertTrue(
                helper,
                "the cut won, and nothing of the montage's carries the body: "
                        + mover.state().layered.moves(),
                montageMove(mover) == null);

        // ⚠️ the control: a cut of another play — another key — still gives way to the START
        mover.requestMontageMove(MontageMoveIntentBlock.START, MONTAGE_REF, 0f, 1f, 0f, 9);
        mover.requestMontageMove(MontageMoveIntentBlock.CANCEL, MONTAGE_REF, 0f, 1f, 0f, 8);
        tick(pigOf);
        assertTrue(
                helper,
                "another play's cut did not take the new travel: "
                        + mover.state().layered.moves(),
                montageMove(mover) != null);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A START runs once, on the tick it was asked for — from a driver who then does nothing
     * as much as from one who keeps walking.</b>
     *
     * <p>⚠️⚠️⚠️ Found by {@code es_mp_forged_travel}, which was looking for something else. The mover
     * holds the last request's blocks between ticks, so that a driver whose producers went quiet
     * keeps asking for what it asked last — and a driver standing still the tick after its START
     * did exactly that, running the START again every tick. Its travel restarted each time and went
     * nowhere, while the server, which applies every request it simulates, ran it once and carried
     * the body; every correction then dragged the owner along after it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartFromADriverWhoThenDoesNothingRunsOnce(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        // something producing input, with nothing to say — a driver standing still — on the copy
        // predicting its own body
        component.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.AUTONOMOUS);
        double x0 = pigOf.getX();

        assertTrue(
                helper,
                "the stream took the start",
                mover.requestMontageMove(MontageMoveIntentBlock.START, MONTAGE_REF, 0f, 1f, 0f, KEY));
        for (int i = 0; i < 6; i++) {
            tick(pigOf);
        }

        MontageRootMotionMove move = montageMove(mover);
        assertTrue(helper, "the travel is running", move != null);
        assertEq(helper, "for six ticks, not started afresh on each: " + move, 0.3f, move.elapsed, 1e-4f);
        assertTrue(helper, "and it carried the body the lunge's way: " + (pigOf.getX() - x0), pigOf.getX() - x0 < -0.8);
        helper.succeed();
    }

    /**
     * <b>A montage's exit arriving a tick late does not take the next montage's travel.</b>
     *
     * <p>⚠️⚠️⚠️ The same invariant as {@link #aMontageEndingTakesOnlyTheTravelItAnchored}, one layer
     * down: that one is about the copy that queued a move itself, this one is about the request
     * stream, where a CANCEL used to name nothing at all and so ended whatever was running.
     *
     * <p>It is the half of the walking-through-an-attack report that survived every earlier fix, precisely
     * because it goes wrong <b>identically on both ends</b> — the request is the same request, so
     * the two agree, no correction is issued, and nothing in the movement logs shows it. What a
     * player sees is an attack with no lunge that their held key walks them through.
     *
     * <p>The sequence: a dodge is cut short by its cancel window on the tick the attack starts, so
     * the attack's START rides tick N and the dodge's own exit is reported on N+1.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLateExitDoesNotCancelTheMontageThatReplacedIt(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);

        // the attack's travel, installed by its own request
        tickWith(mover, startRequest(1, 0f));
        MontageRootMotionMove attack = montageMove(mover);
        assertTrue(helper, "the attack's travel is carrying the body", attack != null);

        // and now the dodge — a DIFFERENT montage — reports that it ended, one tick late
        MoveIntent late = new MoveIntent(2);
        late.block(MontageMoveIntentBlock.TYPE).cancel("some_other_dodge");
        tickWith(mover, late);
        assertTrue(
                helper,
                "the attack's travel survived somebody else's exit: "
                        + mover.state().layered.moves(),
                montageMove(mover) != null);

        // ⚠️ and the attack's OWN exit still ends it, or this would be a fix that never cancels
        MoveIntent mine = new MoveIntent(3);
        mine.block(MontageMoveIntentBlock.TYPE).cancel(MONTAGE_REF);
        tickWith(mover, mine);
        assertTrue(helper, "its own exit ended it", montageMove(mover) == null);
        helper.succeed();
    }

    /**
     * <b>A montage ending takes the travel it anchored, and nothing else.</b>
     *
     * <p>⚠️⚠️⚠️ Found in a player's log, not by reading. The server stands down from carrying a
     * montage the owner predicts — but only while {@code isSteeredByRequests()} is true at the
     * instant it starts. Miss that instant (the first request has not arrived, or the stream went
     * quiet for ten ticks) and the server carries that one itself. Its copy then ends {@code k}
     * ticks after the owner's, and what it ran on the way out was
     * {@code cancelLayeredMoves(MontageRootMotionMove.TYPE)} — <b>whatever montage move is running,
     * not the one it anchored</b>. By then the owner has usually started the next attack and the
     * request stream has already installed its travel, so the old montage's exit killed the new
     * montage's move: the server walked the body with the player's held keys while the client had
     * it carried, so the body walked through its own attack, and the correction pushed that walk onto
     * the client.
     *
     * <p>It is also why an attack sometimes played on the spot and why a chain broke mid-combo —
     * same cancel, landing during a section hand-over.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageEndingTakesOnlyTheTravelItAnchored(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);

        // no request stream yet, so this copy carries the montage itself — the branch the guard in
        // onMontageStarted falls through to. Under the owner's key all the same: it is the owner's
        // play, served here before the owner's requests were
        assertTrue(helper, "nothing is steering it by requests", !mover.isSteeredByRequests());
        int own = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, KEY);
        assertTrue(helper, "it plays", own > 0);
        tick(pigOf);
        assertTrue(helper, "and this copy anchored the travel", montageMove(mover) != null);

        // the owner's stream comes up and installs travel of its own, replacing that move
        receiveAndTick(mover, new MoveIntent(1));
        assertTrue(helper, "the stream is live", mover.isSteeredByRequests());
        receiveAndTick(mover, startRequest(2, 0.25f));
        MontageRootMotionMove owned = montageMove(mover);
        assertTrue(helper, "the owner's request owns the travel now", owned != null);
        assertEq(helper, "anchored where the owner said", 0.25f, owned.startPosition, 1e-4f);

        // and now the copy's own montage ends, k ticks late, as it always does
        assertTrue(helper, "the old montage stops", component.montages().stopInstance(own, 0f));
        for (int i = 0; i < 3; i++) {
            tick(pigOf);
        }
        assertTrue(
                helper,
                "the owner's travel survived a montage it never belonged to: "
                        + mover.state().layered.moves(),
                montageMove(mover) != null);
        helper.succeed();
    }

    // ---- the travel riding the request stream (MontageMoveIntentBlock)

    /**
     * A request that starts the montage's travel — the block an owner's client fills in — naming the
     * play made under {@link #KEY}, which is the one a server here has to be playing to run it.
     */
    private static MoveIntent startRequest(int seq, float position) {
        return startRequest(seq, position, 1f, KEY);
    }

    private static MoveIntent startRequest(int seq, float position, float rate, int key) {
        MoveIntent request = new MoveIntent(seq);
        request.block(MontageMoveIntentBlock.TYPE).start(MONTAGE_REF, position, rate, key);
        return request;
    }

    private static MoveIntent cancelRequest(int seq) {
        MoveIntent request = new MoveIntent(seq);
        request.block(MontageMoveIntentBlock.TYPE).cancel();
        return request;
    }

    /** One server tick fed one request — what ServerPrediction does for each move in the stream. */
    private static void tickWith(MovementComponent mover, MoveIntent request) {
        request.applyTo(mover);
        tick(pigOf);
    }

    @Nullable
    private static MontageRootMotionMove montageMove(MovementComponent mover) {
        for (var move : mover.state().layered.moves()) {
            if (move instanceof MontageRootMotionMove montage) {
                return montage;
            }
        }
        return null;
    }

    /**
     * The move comes in with the request: a START on tick N queues it on tick N — no montage need
     * be playing on this copy at all — and a CANCEL ends it. This is the whole of what the server
     * does for a montage the owner predicted, and it is what a replayed tick re-does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageMoveRequestedThroughTheInputStartsAndEndsOnThoseTicks(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();

        tickWith(mover, new MoveIntent(1));
        assertTrue(helper, "a plain request queues nothing", montageMove(mover) == null);
        tickWith(mover, startRequest(2, 0f));
        MontageRootMotionMove move = montageMove(mover);
        assertTrue(helper, "the request queued the move on its own tick", move != null);
        assertEq(helper, "anchored where the request said", 0f, move.startPosition, 1e-6f);
        for (int seq = 3; seq < 11; seq++) {
            tickWith(mover, new MoveIntent(seq));
        }
        double carried = pigOf.getX() - x0;
        assertTrue(
                helper,
                "and the body travelled the lunge's way with no montage playing here: " + carried,
                carried < -1.0);

        tickWith(mover, cancelRequest(11));
        assertTrue(helper, "a cancel request ends it", montageMove(mover) == null);
        double atCancel = pigOf.getX();
        tickWith(mover, new MoveIntent(12));
        tickWith(mover, new MoveIntent(13));
        // the difference in double, and only then narrowed: these are absolute world coordinates,
        // and a late batch runs far enough out that one float ulp is wider than a block
        assertEq(helper, "and the body stops", 0f, (float) (pigOf.getX() - atCancel), 0.05f);
        helper.succeed();
    }

    /**
     * One request handed in the way the server hands one it has decoded: into the prediction queue,
     * then a tick. Nothing is encoded here — the batch is built in place — so this exercises the
     * queue and the solver, not the packet.
     */
    private static void receiveAndTick(MovementComponent mover, MoveIntent request) {
        mover.prediction()
                .receive(new MoveBatch(
                        1,
                        List.of(request),
                        pigOf.getX(),
                        pigOf.getY(),
                        pigOf.getZ(),
                        mover.state().yaw,
                        mover.state().modeId,
                        MoveBatch.trackOf(mover.state()),
                        MoveBatch.modifiersOf(mover.state())));
        tick(pigOf);
    }

    /**
     * A server whose owner is sending requests queues nothing and cancels nothing for a montage the
     * owner predicted: the owner's requests do both, on the ticks the owner did them. Queueing here
     * too anchored a second copy k ticks late, and the montage's own end here — k ticks after the
     * owner's — took the move away from a body the owner had already stopped moving.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictedMontageOnAServerWithALiveStreamLeavesTheTravelToTheRequests(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        // the owner has been sending: a request has arrived and been simulated
        receiveAndTick(mover, new MoveIntent(1));
        assertTrue(helper, "the stream is live", mover.isSteeredByRequests());
        double x0 = pigOf.getX();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, KEY); // a key: predicted
        assertTrue(helper, "the montage plays", id > 0);
        receiveAndTick(mover, new MoveIntent(2));
        assertTrue(
                helper,
                "the server queued nothing for it: " + mover.state().layered.moves(),
                montageMove(mover) == null);
        assertEq(helper, "and the body stood still", 0f, (float) (pigOf.getX() - x0), 1e-3f);

        receiveAndTick(mover, startRequest(3, 0f));
        assertTrue(helper, "the owner's request is what starts it", montageMove(mover) != null);
        // section F is one second and links to nothing, so the montage ends while the move — sized
        // to the two-second asset — has a second left in it
        for (int seq = 4; seq < 27; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }
        assertTrue(
                helper,
                "the montage has run out",
                component.montages().instances().isEmpty());
        // ⚠️⚠️⚠️ And the travel is STILL THERE, on purpose. This used to assert the opposite — the
        // montage's absence ended the move — and that is the bug this file's subject was rewritten
        // for: the mesh's montage is not the same clock on the two ends, so ending on it made one
        // end run a tick of root motion the other did not. What matters to a player is not whether
        // the move object exists but whether it MOVES them, and the section clamp answers that: the
        // body has been standing still ever since section F's edge.
        assertTrue(helper, "the travel outlives the mesh's montage", montageMove(mover) != null);
        double parked = pigOf.getX();
        for (int seq = 27; seq < 33; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }
        assertEq(
                helper,
                "but it carries the body nowhere past its section's edge",
                0f,
                (float) (pigOf.getX() - parked),
                0.05f);
        // and the owner's cancel, when it comes, is what takes it away — on the tick it names
        receiveAndTick(mover, cancelRequest(33));
        assertTrue(helper, "the owner's cancel ends it", montageMove(mover) == null);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>What is on the mesh cannot change what the body does</b> — Unreal's
     * {@code FLayeredMove_AnimRootMotion_SimDriven} ({@code AnimRootMotionLayeredMove.h:79}) and its
     * own sentence for why it exists: "the simulation is authoritative over root motion position
     * and blend-out timing".
     *
     * <p>⚠️⚠️⚠️ <b>This test used to assert the exact opposite</b>, and that is worth keeping in
     * view. It asserted that cutting the mesh's montage ended the travel with no cancel having
     * arrived — Unreal's <i>game-thread</i> variant, transcribed. Unreal can afford that question
     * because there the montage and the move are queued in one call on one machine; here the same
     * question has a different answer on each copy, because <b>a client advances its montages on
     * the frame and a server on the tick</b>. So the two ends ended their travel a fraction of a
     * tick apart, one ran a tick of root motion the other did not, and the server corrected the
     * owner for the difference — measured on master at 0.243 of a block a roll, and reported as
     * <i>"翻滚完会闪回一段距离"</i>. The old assertion was the bug, written down as a requirement.
     *
     * <p>So: the mesh is cut here and <b>nothing about the body changes</b>. The lunge is a constant
     * rate and the whole run stays inside section F, so the five ticks before the cut and the eight
     * after it must cover the same distance <i>per tick</i> — which is a stronger statement than any
     * threshold on a total, and the right shape for a failure that is exactly one tick.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void cuttingTheMeshsMontageDoesNotChangeWhereTheBodyGoes(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        receiveAndTick(mover, new MoveIntent(1));

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, KEY); // a key: predicted
        receiveAndTick(mover, startRequest(2, 0f));
        assertTrue(helper, "the owner's request installed the travel", montageMove(mover) != null);
        double x0 = pigOf.getX();
        for (int seq = 3; seq < 8; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }
        double beforeTheCut = pigOf.getX();
        double perTickBefore = (beforeTheCut - x0) / 5.0;
        assertTrue(helper, "which is carrying the body: " + (beforeTheCut - x0), beforeTheCut - x0 < -0.2);

        // cut, the way a combo cuts the swing before it — and no cancel request is ever sent
        assertTrue(helper, "the montage is cut", component.montages().stopInstance(id, 0.2f));
        for (int seq = 8; seq < 16; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }
        assertTrue(
                helper, "the montage has gone", component.montages().instances().isEmpty());
        assertTrue(helper, "and the travel has not: " + mover.state().layered.moves(), montageMove(mover) != null);
        double perTickAfter = (pigOf.getX() - beforeTheCut) / 8.0;
        assertEq(
                helper,
                "the cut changed the rate the body travels at: " + perTickBefore + " a tick before it, " + perTickAfter
                        + " after",
                (float) perTickBefore,
                (float) perTickAfter,
                1e-3f);

        // and the exit that names a tick is what ends it, as it does everywhere else in this file
        receiveAndTick(mover, cancelRequest(16));
        assertTrue(helper, "the owner's cancel ends it", montageMove(mover) == null);
        double atCancel = pigOf.getX();
        receiveAndTick(mover, new MoveIntent(17));
        receiveAndTick(mover, new MoveIntent(18));
        assertEq(helper, "and the body stops being carried", 0f, (float) (pigOf.getX() - atCancel), 0.05f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A montage that is CUT stops carrying the body at the cut.</b>
     *
     * <p>The last piece of the reported "hf_man 按住方向键，翻滚完会往回闪现一小段再继续走". The
     * travel is deliberately not scaled by the montage's weight while it blends out, so between the
     * cut and the blend-out finishing the body went on receiving the clip's motion at <b>full
     * strength while the animation faded</b>. A dodge that ends by stepping back — which this clip
     * is, out and back inside one segment — therefore played exactly that step back into a body
     * whose player had already gone back to walking. The animation nobody saw; the displacement
     * everybody did.
     *
     * <p>⚠️ Cut at the FAR point, which is the whole test: everything after the cut in this clip is
     * backwards, so "did the cut take" and "did the body come back" are the same measurement.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageCutPartWayThroughLeavesTheBodyWhereItWasCut(GameTestHelper helper) {
        Clip there = outAndBack("out_and_back", 4f);
        Montage montage = ESGameTestHelpers.montageOf("dodge_montage", there);
        var component = onAMovingPig(helper, there, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        // half the clip: out at full speed, and about to come back
        for (int i = 0; i < 10; i++) {
            frameThenTick(pigOf);
        }
        double atTheFarPoint = pigOf.getX();
        assertTrue(helper, "it lunged out first: " + (atTheFarPoint - x0), atTheFarPoint - x0 < -1.0);

        // cut it, the way a cancel window does, with a blend-out to fade over
        assertTrue(helper, "the montage is cut", component.montages().stopInstance(id, FADE));
        for (int i = 0; i < 12; i++) {
            frameThenTick(pigOf);
        }
        // ⚠️ The travel FADES with the picture rather than ending at the cut — see
        // MontageRootMotionMove.fadeFrom — so what must be true once the blend is over is that it
        // has gone, on its own clock, through the group's one door.
        assertTrue(
                helper,
                "the travel outlived its own fade: " + mover.state().layered.moves(),
                mover.state().layered.moves().isEmpty());
        /*
         * ⭐⭐⭐ <b>The fade has to ATTENUATE the rest of the clip, not deliver it.</b>
         *
         * Everything after the far point in this clip is backwards, so the travel the body receives
         * after the cut measures the fade directly. Un-faded, {@code FADE} seconds of it is
         * {@code 8 b/s × FADE}; a linear fade halves that. The bound below is the midpoint of the
         * two, so it fails whichever way it goes wrong.
         *
         * ⚠️⚠️ Both ways have shipped. Full strength through the blend played a dodge's backward
         * tail into a walking body — "翻滚完会往回闪现一小段". Stopping dead at the cut handed the
         * body to the movement keys while the attack was still on screen, and the transition became
         * a jump — "闪身取消后的动画直接跳到走路,没有插值".
         *
         * ⚠️ And it must then STOP, rather than coasting on the clip's last velocity:
         * {@code LayeredMoveGroup.cancel} once removed a move without collecting its
         * {@link FinishVelocity}, which is a block of backwards slide on its own.
         */
        float unfaded = 8f * FADE;
        double afterTheCut = Math.abs(pigOf.getX() - atTheFarPoint);
        assertTrue(
                helper,
                "the fade delivered the clip rather than attenuating it: " + afterTheCut + " against " + unfaded
                        + " un-faded",
                afterTheCut < unfaded * 0.75);
        double settled = pigOf.getX();
        for (int i = 0; i < 6; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "and then it coasted on", 0f, (float) (pigOf.getX() - settled), 0.05f);
        helper.succeed();
    }

    /**
     * Before the owner's first request has arrived — a script's Begin Play plays the montage the
     * frame the prefab mounts — the server carries the move itself, as for an authority's own
     * montage, so a watcher's proxy has something to carry; the owner's request, when it comes,
     * replaces that move on the tick it names rather than adding a second one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPredictedMontageBeforeAnyRequestIsCarriedHereUntilTheRequestReplacesIt(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        assertTrue(helper, "nobody has asked yet", !mover.isSteeredByRequests());

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, KEY);
        assertTrue(helper, "the montage plays", id > 0);
        MontageRootMotionMove own = montageMove(mover);
        assertTrue(helper, "and this copy queued its move, having no stream to wait for", own != null);
        tick(pigOf);
        tick(pigOf);
        assertTrue(helper, "which ran", own.elapsed > 0f);

        receiveAndTick(mover, startRequest(1, 0f));
        MontageRootMotionMove replaced = montageMove(mover);
        assertTrue(
                helper,
                "the owner's request replaced it rather than stacking",
                replaced != null
                        && replaced != own
                        && mover.state().layered.moves().stream()
                                        .filter(m -> m instanceof MontageRootMotionMove)
                                        .count()
                                == 1);
        assertTrue(
                helper, "anchored afresh on the request's tick: " + replaced.elapsed, replaced.elapsed < own.elapsed);
        helper.succeed();
    }

    /**
     * A move that came in with a request is re-queued on the same tick when that tick is replayed
     * — which is what makes a correction that reaches back before it land in the same place.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRequestedMontageMoveIsReplayedOnTheSameTick(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        double x0 = pigOf.getX();

        int seq = 1;
        for (int i = 0; i < 4; i++) {
            tickWith(mover, new MoveIntent(seq++));
        }
        // the backend is fresh and numbers from zero, so four ticks leave the mark on tick three
        int mark = backend.latestTick();
        assertEq(helper, "the ring recorded one frame per tick", 3, mark);
        tickWith(mover, new MoveIntent(seq++));
        tickWith(mover, startRequest(seq++, 0f)); // two ticks after the mark
        for (int i = 0; i < 6; i++) {
            tickWith(mover, new MoveIntent(seq++));
        }
        double x = pigOf.getX();
        double z = pigOf.getZ();
        MoveState expected = mover.state().copy();
        MontageRootMotionMove ran = montageMove(mover);
        assertTrue(helper, "the request's move is running", ran != null);
        float elapsed = ran.elapsed;
        assertTrue(helper, "and has been for several ticks: " + elapsed, elapsed > 0.2f);
        assertTrue(helper, "it went somewhere first: " + (x - x0), Math.abs(x - x0) > 0.5);

        assertTrue(helper, "the mark was still in the ring", backend.replayFrom(mover, pigOf, mark));
        assertTrue(helper, "replayed to the same x: " + x + " vs " + pigOf.getX(), Math.abs(x - pigOf.getX()) < 1e-9);
        assertTrue(helper, "and z", Math.abs(z - pigOf.getZ()) < 1e-9);
        assertTrue(
                helper,
                "and to the same state, the move's elapsed included",
                mover.state().matches(expected));
        MontageRootMotionMove replayed = montageMove(mover);
        assertTrue(helper, "with the move still running", replayed != null);
        assertEq(helper, "and at the same point in it", elapsed, replayed.elapsed, 1e-6f);
        helper.succeed();
    }

    // ---- the server's check on the travel a client asks for (MontageClaims)

    /**
     * ⭐⭐⭐ <b>A START the server is not playing runs on the client's word for half a second at most</b>
     * — then the server takes the travel back, and from then on runs no START its own play does not
     * bear out on arrival.
     *
     * <p>The half second is for an honest client whose play's RPC reaches the server after the
     * request: without it, that client would be pulled back every time. Ours send the RPC first and
     * never need it — which is what the MP scenarios' {@code EsMpStage.checkMontageClaims} holds them
     * to.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartTheServerIsNotPlayingRunsOnlyForTheGraceAndIsTakenBack(GameTestHelper helper) {
        WarnOnce.forget();
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        receiveAndTick(mover, new MoveIntent(1));

        // nothing here plays under KEY
        receiveAndTick(mover, startRequest(2, 0f));
        assertTrue(helper, "run on the client's word for now", montageMove(mover) != null);
        // MontageClaims.GRACE_TICKS is ten: the START's own tick and nine more are inside it
        int seq = 3;
        for (; seq <= 11; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }
        assertTrue(helper, "still inside the grace", montageMove(mover) != null);
        receiveAndTick(mover, new MoveIntent(seq++));
        assertTrue(
                helper,
                "taken back once the grace ran out: " + mover.state().layered.moves(),
                montageMove(mover) == null);
        assertEq(helper, "counted as taken back", 1, mover.montageClaimsCancelled());
        // ⚠️ the body being pulled back is all a player would see; the log is where it says why
        assertTrue(helper, "and it said why", WarnOnce.said("montage-travel:NOT_PLAYED"));
        double atTakeBack = pigOf.getX();
        receiveAndTick(mover, new MoveIntent(seq++));
        receiveAndTick(mover, new MoveIntent(seq++));
        assertEq(helper, "and the body stops being carried", 0f, (float) (pigOf.getX() - atTakeBack), 0.05f);

        receiveAndTick(mover, startRequest(seq++, 0f, 1f, KEY + 1));
        assertTrue(helper, "a second START nothing plays is refused outright", montageMove(mover) == null);
        assertEq(helper, "counted as refused", 1, mover.montageClaimsRejected());
        assertTrue(helper, "and said why", WarnOnce.said("montage-travel:UNPROVEN"));

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, KEY + 2);
        assertTrue(helper, "the server plays one", id > 0);
        receiveAndTick(mover, startRequest(seq, 0f, 1f, KEY + 2));
        assertTrue(helper, "and the START its play bears out runs again", montageMove(mover) != null);
        assertEq(helper, "counted as borne out", 1, mover.montageClaimsConfirmed());
        helper.succeed();
    }

    /**
     * A START under no key names no play, and runs nothing — even with the montage playing here. Said once for the
     * reason, not once per montage named: the name is the client's (doc 33 §37.12).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartUnderNoKeyIsRefusedAndMovesNothing(GameTestHelper helper) {
        WarnOnce.forget();
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        receiveAndTick(mover, new MoveIntent(1));
        assertTrue(
                helper,
                "the server plays the montage, under a key as a predicted play is",
                component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, KEY) > 0);
        double x0 = pigOf.getX();

        receiveAndTick(mover, startRequest(2, 0f, 1f, 0));
        for (int seq = 3; seq < 8; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }

        assertTrue(helper, "no travel: " + mover.state().layered.moves(), montageMove(mover) == null);
        assertEq(helper, "the body stood still", 0f, (float) (pigOf.getX() - x0), 1e-3f);
        assertEq(helper, "counted as refused", 1, mover.montageClaimsRejected());
        assertTrue(helper, "and said why", WarnOnce.said("montage-travel:NO_KEY"));
        MoveIntent another = new MoveIntent(8);
        another.block(MontageMoveIntentBlock.TYPE).start("estest:another_montage", 0f, 1f, 0);
        receiveAndTick(mover, another);
        assertEq(helper, "another refused the same way", 2, mover.montageClaimsRejected());
        assertTrue(helper, "⭐ and nothing kept of the name it gave", !WarnOnce.saidAny("montage-travel:NO_KEY:"));
        helper.succeed();
    }

    /** A START naming a montage this side has not got runs nothing, and says so — once, whatever it names next. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartNamingAMontageThisSideHasNotGotSaysSoOnce(GameTestHelper helper) {
        WarnOnce.forget();
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        receiveAndTick(mover, new MoveIntent(1));
        MoveIntent nowhere = new MoveIntent(2);
        nowhere.block(MontageMoveIntentBlock.TYPE).start("estest:montage_nowhere", 0f, 1f, KEY);
        receiveAndTick(mover, nowhere);
        assertTrue(helper, "no travel: " + mover.state().layered.moves(), montageMove(mover) == null);
        assertTrue(helper, "⭐ said so", WarnOnce.said("montage-travel-unresolved"));
        helper.succeed();
    }

    /** How fast the travel runs is the server's play's to say, not the request's. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartRunsAtTheRateTheServersPlayGoesAt(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = ESGameTestHelpers.montageOf("lunge_montage", lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        receiveAndTick(mover, new MoveIntent(1));
        assertTrue(
                helper,
                "the server plays it at half speed",
                component.montages().play(montage, MONTAGE_REF, 0.5f, 0f, true, KEY) > 0);

        receiveAndTick(mover, startRequest(2, 0f, 2f, KEY));

        MontageRootMotionMove move = montageMove(mover);
        assertTrue(helper, "it runs", move != null);
        assertEq(helper, "at the play's half speed, not the double the request asked for", 0.5f, move.playRate, 0f);
        assertEq(helper, "counted as borne out", 1, mover.montageClaimsConfirmed());
        helper.succeed();
    }

    /**
     * A START whose play the server makes a moment later — the RPC behind the request arriving after
     * it — runs no faster than real time until the play turns up, and then at the play's own pace,
     * from where the play is.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStartWhosePlayArrivesLaterGoesAtThePlaysPaceOnceItDoes(GameTestHelper helper) {
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        receiveAndTick(mover, new MoveIntent(1));

        receiveAndTick(mover, startRequest(2, 0f, 2f, KEY));
        MontageRootMotionMove provisional = montageMove(mover);
        assertTrue(helper, "run on the client's word", provisional != null);
        assertEq(helper, "no faster than real time until the play bears it out", 1f, provisional.playRate, 0f);

        assertTrue(helper, "the play arrives", component.montages().play(montage, MONTAGE_REF, 2f, 0f, true, KEY) > 0);
        receiveAndTick(mover, new MoveIntent(3));

        MontageRootMotionMove borneOut = montageMove(mover);
        assertTrue(helper, "still running", borneOut != null);
        assertEq(helper, "at the play's double pace now", 2f, borneOut.playRate, 0f);
        assertEq(helper, "counted as borne out", 1, mover.montageClaimsConfirmed());
        helper.succeed();
    }

    /**
     * A claimed travel may not outlive the play it claims by more than the grace a CANCEL needs to
     * arrive in. The server's play cut by something the server did and no CANCEL ever coming, the
     * server takes the travel back itself. {@link #cuttingTheMeshsMontageDoesNotChangeWhereTheBodyGoes}
     * is the other half: inside the grace, the cut changes nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClaimedTravelThatOutlivesItsPlayIsTakenBack(GameTestHelper helper) {
        WarnOnce.forget();
        Clip lunge = lunge();
        Clip retreat = retreat();
        Montage montage = lungeThenRetreat(lunge, retreat);
        var component = onAMovingPig(helper, montage, lunge, retreat);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        receiveAndTick(mover, new MoveIntent(1));
        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true, KEY);
        receiveAndTick(mover, startRequest(2, 0f));
        assertEq(helper, "borne out", 1, mover.montageClaimsConfirmed());

        assertTrue(helper, "the server's play is cut", component.montages().stopInstance(id, 0f));
        // MontageClaims.END_GRACE_TICKS is twenty; the travel, sized to the two-second asset, has
        // another thirty-eight ticks in it
        int seq = 3;
        for (; seq < 3 + 18; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }
        assertTrue(helper, "inside the grace the CANCEL may still be coming", montageMove(mover) != null);
        for (; seq < 3 + 24; seq++) {
            receiveAndTick(mover, new MoveIntent(seq));
        }
        assertTrue(
                helper,
                "and past it the server took the travel back: "
                        + mover.state().layered.moves(),
                montageMove(mover) == null);
        assertEq(helper, "counted as taken back", 1, mover.montageClaimsCancelled());
        assertTrue(helper, "and said why", WarnOnce.said("montage-travel:OUTLIVED"));
        helper.succeed();
    }
}
