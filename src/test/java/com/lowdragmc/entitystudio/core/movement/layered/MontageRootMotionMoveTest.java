package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link MontageRootMotionMove}: a montage's travel as the solver sees it (doc 24 §4.4). */
class MontageRootMotionMoveTest {

    private static final float EPS = 1e-4f;
    private static final MontageBlend INSTANT = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final MoveSettings settings = new MoveSettings();
    private final ProposedMove out = new ProposedMove();

    /** A 1 s clip whose root travels {@code x} along +x, offered as root motion or not. */
    static Clip lunge(String name, float x, boolean offered) {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, x, 0f, 0f});
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(offered);
    }

    /** One slot, the given clips end to end. */
    static Montage montage(Clip... clips) {
        java.util.ArrayList<MontageSegment> segments = new java.util.ArrayList<>();
        float cursor = 0f;
        for (Clip clip : clips) {
            segments.add(new MontageSegment(clip.name(), cursor, clip.duration()));
            cursor += clip.duration();
        }
        return new Montage("m", Montage.DEFAULT_GROUP, List.of(new MontageSlotTrack("DefaultSlot", segments)),
                Montage.defaultSections(), INSTANT, INSTANT, -1f, true, "", 0, Clip.NO_NOTIFIES);
    }

    static MontageAssets library(Montage montage, Clip... clips) {
        return new MontageAssets() {
            @Override
            public Montage montage(String ref) {
                return "lib:m".equals(ref) ? montage : null;
            }

            @Override
            public Clip clip(String name) {
                for (Clip clip : clips) {
                    if (clip.name().equals(name)) {
                        return clip;
                    }
                }
                return null;
            }
        };
    }

    private MoveMixMode generate(LayeredMoveGroup group, float dt) {
        input.dt = dt;
        out.reset();
        return group.generate(state, input, env, settings, out);
    }

    @Test
    void theClipsTravelBecomesAVelocityTurnedIntoTheBodysFacing() {
        Clip lunge = lunge("lunge", 4f, true);
        env.assets = library(montage(lunge), lunge);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, 1f, 1f));

        // yaw 0 faces +z in Minecraft; the model's +x, after its half turn, points along −x
        state.yaw = 0f;
        assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, generate(group, 0.05f));
        assertEquals(-4f, out.velocity.x, EPS);
        assertEquals(0f, out.velocity.y, EPS);
        assertEquals(0f, out.velocity.z, EPS);

        // a body facing −x (yaw 90) carries the same travel along −z
        state.yaw = 90f;
        generate(group, 0.05f);
        assertEquals(0f, out.velocity.x, EPS);
        assertEquals(-4f, out.velocity.z, EPS);
    }

    @Test
    void itReadsThePositionItComputesNotTheMontagesAndOnlyFromClipsThatOfferTravel() {
        // two segments: the first offers its travel, the second does not
        Clip offered = lunge("offered", 4f, true);
        Clip declined = lunge("declined", 40f, false);
        env.assets = library(montage(offered, declined), offered, declined);
        LayeredMoveGroup group = new LayeredMoveGroup();
        // started three quarters of the way through the first segment, at double speed
        group.add(MontageRootMotionMove.of("lib:m", 0.75f, 2f, 2f, 1f));
        state.yaw = 180f;   // facing −z: the model's +x is the world's +x

        // 0.75 → 0.85 of the first segment: 0.4 blocks in 0.05 s
        generate(group, 0.05f);
        assertEquals(8f, out.velocity.x, EPS);
        // 0.85 → 0.95
        generate(group, 0.05f);
        assertEquals(8f, out.velocity.x, EPS);
        // 0.95 → 1.05: the last 0.05 of the offered clip, then the declined one contributes nothing
        generate(group, 0.05f);
        assertEquals(0.2f / 0.05f, out.velocity.x, EPS);
        // inside the declined segment: an override of zero, not an absent move
        assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, generate(group, 0.05f));
        assertEquals(0f, out.velocity.x, EPS);
    }

    @Test
    void withoutItsAssetsItContributesNothingRatherThanStoppingTheBody() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, 1f, 1f));
        assertNull(generate(group, 0.05f), "no library: no contribution");
        env.assets = library(montage(lunge("lunge", 4f, true)));   // the montage, but not its clip
        assertNull(generate(group, 0.05f), "a montage whose clips are missing offers no travel");
        assertFalse(group.isEmpty(), "and the move waits rather than ending");
    }

    @Test
    void itLastsAsLongAsTheMontageHasLeftAtItsRate() {
        assertEquals(1f, MontageRootMotionMove.of("m", 0f, 1f, 1f, 1f).duration, EPS);
        assertEquals(0.25f, MontageRootMotionMove.of("m", 0.5f, 2f, 1f, 1f).duration, EPS);
        assertEquals(0.4f, MontageRootMotionMove.of("m", 0.8f, -2f, 1f, 1f).duration, EPS, "backwards: down to the start");
        assertTrue(MontageRootMotionMove.of("m", 0.5f, 0f, 1f, 1f).duration < 0f, "parked: until cancelled");
        MontageRootMotionMove fresh = MontageRootMotionMove.of("m", 0f, 1f, 1f, 1f);
        // ⚠️ Except the vertical: this move's dy is always zero (the importer leaves vertical
        // motion in the pose), so overriding with it could only delete the mode's gravity
        assertSame(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, fresh.mixMode);
        assertSame(FinishVelocity.Mode.SET, fresh.finish.mode, "a lunge ends where it lands");
        assertEquals(0f, fresh.finish.velocity.length(), EPS);
    }

    @Test
    void aClipsUnitsAreTurnedIntoBlocksByTheModelScale() {
        // ⚠️ A clip's root motion is in the MESH's units. An imported fox is a hundred units tall,
        // so its travel has to be scaled by what the renderer scales the prefab by, or the body
        // goes a hundred and forty times too far while the mesh lunges normally.
        Clip lunge = lunge("lunge", 4f, true);
        env.assets = library(montage(lunge), lunge);
        state.yaw = 180f;   // facing −z: the model's +x is the world's +x

        LayeredMoveGroup full = new LayeredMoveGroup();
        full.add(MontageRootMotionMove.of("lib:m", 0f, 1f, 1f, 1f));
        generate(full, 0.05f);
        assertEquals(4f, out.velocity.x, EPS);

        LayeredMoveGroup quarter = new LayeredMoveGroup();
        quarter.add(MontageRootMotionMove.of("lib:m", 0f, 1f, 1f, 0.25f));
        generate(quarter, 0.05f);
        assertEquals(1f, out.velocity.x, EPS, "a prefab drawn at a quarter size travels a quarter as far");
    }

    @Test
    void itRoundTripsThroughTheWireWithItsProgress() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        MontageRootMotionMove move = MontageRootMotionMove.of("lib:m", 0.25f, 1.5f, 2f, 0.75f);
        move.elapsed = 0.15f;
        // ⚠️ The shared half of the frame used to be asserted against the constructor's own
        // defaults: duration and priority were never read back at all, and the finish settings were
        // the constructor's stop(), which is three zeros — a read that skipped the vector entirely
        // would have produced the same three zeros from readBase's maintain().
        move.priority = 3;
        move.finish.settleAt(0.5f, -1f, 2f);
        group.add(move);
        ESStateBytes bytes = new ESStateBytes(64);
        group.write(bytes);
        LayeredMoveGroup decoded = new LayeredMoveGroup();
        decoded.read(ESStateBytes.reading(bytes.toByteArray()));
        assertEquals(1, decoded.size());
        MontageRootMotionMove back = (MontageRootMotionMove) decoded.moves().getFirst();
        assertSame(MontageRootMotionMove.TYPE, back.type());
        assertEquals("lib:m", back.montageRef);
        assertEquals(0.25f, back.startPosition, EPS);
        assertEquals(1.5f, back.playRate, EPS);
        assertEquals(0.75f, back.modelScale, EPS, "the scale too: a proxy rebuilds the move from these bytes alone");
        assertEquals(0.15f, back.elapsed, EPS, "elapsed too — a move that forgets its progress restarts on every correction");
        assertEquals((2f - 0.25f) / 1.5f, back.duration, EPS, "and how long it has left, which is what expires it");
        assertEquals(3, back.priority);
        assertSame(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, back.mixMode);
        assertSame(FinishVelocity.Mode.SET, back.finish.mode);
        assertEquals(0.5f, back.finish.velocity.x, EPS);
        assertEquals(-1f, back.finish.velocity.y, EPS);
        assertEquals(2f, back.finish.velocity.z, EPS);
    }

    /**
     * ⚠️ The presence bit the other way round. This move's constructor calls {@code finish.stop()},
     * so a freshly decoded one is {@code SET} before a byte has been read — {@code readBase} has to
     * clear it first, or a sender that dropped its finish settings would find them still standing
     * on the other side.
     */
    @Test
    void aMoveThatLeftItsFinishSettingsBehindArrivesWithoutThem() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        MontageRootMotionMove move = MontageRootMotionMove.of("lib:m", 0f, 1f, 1f, 1f);
        move.finish.maintain();
        group.add(move);
        ESStateBytes bytes = new ESStateBytes(64);
        group.write(bytes);
        LayeredMoveGroup decoded = new LayeredMoveGroup();
        decoded.read(ESStateBytes.reading(bytes.toByteArray()));
        MontageRootMotionMove back = (MontageRootMotionMove) decoded.moves().getFirst();
        assertSame(FinishVelocity.Mode.MAINTAIN, back.finish.mode);
        assertEquals(0f, back.finish.velocity.length(), 0f);
    }

    /** Nothing in the way: whatever the solver asks for is what happens. */
    private static final class OpenAir implements MoveExecutor {
        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
        }
    }

    /**
     * ⚠️ The mix mode through the <b>real solver with the real move</b>. {@code MoveSolverTest}
     * proves {@code OVERRIDE_EXCEPT_VERTICAL_VELOCITY} with a hand-built {@code LinearVelocityMove}
     * and everything else in this file proves this move's arithmetic with no solver anywhere — so
     * nothing joined the two, and a montage move that overrode the vertical after all would pass
     * in both files.
     *
     * <p>Measured against a control body with no layered move rather than against a threshold:
     * {@code y < -1} would hold just as well for a fall that had been damaged as for one that had
     * not.
     */
    @Test
    void inTheSolverItOwnsTheHorizontalAndLeavesTheFallExactlyAsTheModeComputedIt() {
        Clip lunge = lunge("lunge", 4f, true);
        env.assets = library(montage(lunge), lunge);
        ModeTable modes = new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .starting(MovementModes.WALKING);

        MoveState carried = new MoveState();
        carried.modeId = MovementModes.FALLING;    // stepped off the ledge
        carried.yaw = 180f;                        // facing −z: the model's +x is the world's +x
        carried.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, 1f, 1f));

        MoveState bare = new MoveState();          // the same body, off the same ledge, no montage
        bare.modeId = MovementModes.FALLING;
        bare.yaw = 180f;

        MoveSolver.Scratch carriedScratch = new MoveSolver.Scratch();
        MoveSolver.Scratch bareScratch = new MoveSolver.Scratch();
        for (int tick = 0; tick < 4; tick++) {
            MoveSolver.step(carried, new MoveInput(), env, settings, modes, new OpenAir(), carriedScratch);
            MoveSolver.step(bare, new MoveInput(), new MoveEnv(), settings, modes, new OpenAir(), bareScratch);
        }

        assertEquals(4f, carried.velocity.x, EPS, "the montage owns the horizontal");
        assertEquals(0f, bare.velocity.x, EPS);
        assertEquals(bare.velocity.y, carried.velocity.y, 0f,
                "and the mode's gravity came through untouched, to the last bit");
        assertTrue(carried.velocity.y < 0f, "which is a fall and not a zero: " + carried.velocity.y);
    }
}
