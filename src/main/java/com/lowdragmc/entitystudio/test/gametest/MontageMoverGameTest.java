package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

/**
 * A montage's root motion on an entity that has a mover (doc 24 §4.4): the travel becomes a
 * {@link MontageRootMotionMove} in the mover's state and carries the <b>entity</b>, and the mesh
 * does not also walk off inside its prefab. Where the P4 test ({@code MontageGameTest}) moved the
 * tree's transform, this moves the body.
 */
@GameTestHolder(EntityStudio.MODID)
public class MontageMoverGameTest {

    private static final String MONTAGE_REF = "lunge_m";

    /** {@code SequencePlayer(idle) → Slot(DefaultSlot) → Output}: the shape a montage needs. */
    private static AnimationBlueprint slotBlueprint() {
        return clipBlueprint("idle", MontageSlotTrack.DEFAULT_SLOT);
    }

    /** A 1 s clip whose root travels four blocks along the model's +x. */
    private static Clip lunge() {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, 1f}, new float[]{0, 0, 0, 4f, 0, 0});
        return new Clip("lunge", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    private static Montage montageOf(Clip clip) {
        return ESGameTestHelpers.montageOf("lunge_montage", clip);
    }

    private static net.minecraft.world.entity.Entity pigOf;

    /** A 1 s clip whose root travels four blocks along the model's −x — the lunge's opposite. */
    private static Clip retreat() {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, 1f}, new float[]{0, 0, 0, -4f, 0, 0});
        return new Clip("retreat", 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    /** Two sections, a lunge then a retreat, not linked: what a dodge with a forward and a back section is. */
    private static Montage lungeThenRetreat(Clip lunge, Clip retreat) {
        return new Montage("lunge_then_retreat", Montage.DEFAULT_GROUP,
                java.util.List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, java.util.List.of(
                        new com.lowdragmc.entitystudio.core.montage.MontageSegment(lunge.name(), 0f, 1f),
                        new com.lowdragmc.entitystudio.core.montage.MontageSegment(retreat.name(), 1f, 1f)))),
                java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSection("F", 0f),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("B", 1f)),
                ESGameTestHelpers.noBlend(), ESGameTestHelpers.noBlend(),
                -1f, true, "", 0, new com.lowdragmc.entitystudio.core.notify.NotifyEvent[0]);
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
        var component = giveBlueprint(pig, slotBlueprint(),
                clipLibrary(ref -> {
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
        Montage montage = montageOf(lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        var owner = component.owner();
        float localBefore = owner.transform().localPosition().x;
        double x0 = pigOf.getX();
        double z0 = pigOf.getZ();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        assertEq(helper, "a root-motion move was queued on the mover", 1, mover.state().layered.size());
        assertTrue(helper, "and it is the montage's", mover.state().layered.moves().getFirst() instanceof MontageRootMotionMove);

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
        assertEq(helper, "half a second of a four-block-per-second lunge, along −x because the body faces +z",
                -2f, (float) dx, 0.25f);
        assertEq(helper, "and nothing sideways", 0f, (float) dz, 0.2f);
        assertEq(helper, "the mesh did not also walk off inside its prefab", localBefore,
                owner.transform().localPosition().x, 1e-4f);

        for (int i = 0; i < 12; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "the whole lunge, and no more", -4f, (float) (pigOf.getX() - x0), 0.3f);
        // ⚠️ This montage has auto blend-out off, so it PARKS at its end rather than ending — the
        // bridge's cancel never runs here. What empties the group is the move's own duration, and
        // that is what this line proves. The bridge's cancel has its own test below.
        assertTrue(helper, "the montage is parked at its end, not ended",
                !component.montages().instances().isEmpty());
        assertTrue(helper, "and the move expired on its own duration", mover.state().layered.isEmpty());
        assertTrue(helper, "and the body stopped rather than sliding on: " + mover.state().horizontalSpeed(),
                mover.state().horizontalSpeed() < 0.5f);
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
        Montage montage = new Montage("four_lunges", Montage.DEFAULT_GROUP,
                java.util.List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                ESGameTestHelpers.noBlend(),
                new com.lowdragmc.entitystudio.core.montage.MontageBlend(0.1f,
                        com.lowdragmc.entitystudio.core.montage.AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, new com.lowdragmc.entitystudio.core.notify.NotifyEvent[0]);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        double x0 = pigOf.getX();

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        assertTrue(helper, "and queued its move", mover.state().layered.moves().stream().anyMatch(m -> m instanceof MontageRootMotionMove));
        int calls = 0;
        while (!component.montages().instances().isEmpty() && calls < 120) {
            frameThenTick(pigOf);
            calls++;
        }
        assertTrue(helper, "the first section ran out and the montage ended on its own, after " + calls + " calls", calls < 120);
        assertTrue(helper, "the move went with it rather than living on the asset's length: " + mover.state().layered.moves(),
                mover.state().layered.moves().stream().noneMatch(m -> m instanceof MontageRootMotionMove));
        double whenItEnded = pigOf.getX() - x0;
        for (int i = 0; i < 30; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "and the body stayed where the first section left it: the other sections' travel was not played into it",
                (float) whenItEnded, (float) (pigOf.getX() - x0), 0.3f);
        helper.succeed();
    }

    /** Stopping the montage early takes the move with it — the body does not keep lunging. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void stoppingTheMontageEndsItsMove(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageOf(lunge);
        var component = onAMovingPig(helper, lunge, montage);
        MovementComponent mover = ESEntityRuntime.mover(pigOf);
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        for (int i = 0; i < 4; i++) {
            frameThenTick(pigOf);
        }
        assertEq(helper, "the move is running", 1, mover.state().layered.size());
        component.montages().stop(0f, montage);
        frameThenTick(pigOf);   // the stop terminates on the next advance, whose join fires Ended
        assertTrue(helper, "the montage is gone", component.montages().instances().isEmpty());
        assertTrue(helper, "and so is its move", mover.state().layered.isEmpty());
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
                .filter(m -> m instanceof MontageRootMotionMove).findFirst().orElse(null);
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
                .filter(m -> m instanceof MontageRootMotionMove).findFirst().orElse(null);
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
}
