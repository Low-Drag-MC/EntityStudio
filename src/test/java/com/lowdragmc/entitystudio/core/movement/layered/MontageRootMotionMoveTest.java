package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageAssets;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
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

    /**
     * A montage {@code seconds} long that travels nowhere — for the call sites that only care how
     * long the asset is, which is what {@link MontageRootMotionMove#of} reads it for.
     */
    static Montage lasting(float seconds) {
        Track still = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, seconds}, new float[]{0f, 0f, 0f, 0f, 0f, 0f});
        return montage(new Clip("filler", seconds, false, new Track[0], Clip.NO_NOTIFIES,
                new RootMotionTrack(still, 1f)));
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

    /** Runs a stopped montage's blend-out out, so that its instance is let go. */
    private static void drain(MontagePlayer montages) {
        for (int step = 0; step < 20 && !montages.instances().isEmpty(); step++) {
            montages.advance(0.05f);
        }
        assertTrue(montages.instances().isEmpty(), "the montage has gone");
    }

    /** A player that can resolve the given clips — what the mesh of the body is running. */
    static MontagePlayer player(Clip... clips) {
        return new MontagePlayer(name -> {
            for (Clip clip : clips) {
                if (clip.name().equals(name)) {
                    return clip;
                }
            }
            return null;
        });
    }

    private MoveMixMode generate(LayeredMoveGroup group, float dt) {
        input.dt = dt;
        out.reset();
        return group.generate(state, input, env, settings, out);
    }

    /** A clip that travels and also turns — the shape the importer does not produce yet. */
    static Clip turning(String name, float x, float yawRadians) {
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 0f, 0f, x, 0f, 0f});
        float half = yawRadians * 0.5f;
        Track spin = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR,
                new float[]{0f, 1f},
                new float[]{0f, 0f, 0f, 1f, 0f, (float) Math.sin(half), 0f, (float) Math.cos(half)});
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES,
                new RootMotionTrack(travel, spin, 1f)).withRootMotionEnabled(true);
    }

    /**
     * ⭐⭐⭐ <b>A clip with no heading does not claim the body's turning.</b>
     *
     * <p>Reported from a world: hold a direction, roll, and the body snaps back when the roll
     * ends. This move mixes as an override, so once the mixer was corrected to Unreal's rule — an
     * override carries its angular velocity — it became an override proposing <b>zero</b> turn,
     * and it erased the turn the walking mode had proposed toward the held direction.
     *
     * <p>⚠️⚠️ Unreal never hits this because its root motion always carries a rotation. Ours does
     * not yet: {@code RootMotionTrack} records that the importer passes null for the yaw curve
     * until a swing-twist decomposition lands. So the move has to be able to say "no opinion",
     * which is what {@code ProposedMove.hasAngularVelocity} is for.
     */
    @Test
    void aClipWithNoHeadingLeavesTheTurningToTheMode() {
        Clip straight = lunge("straight", 4f, true);
        Montage asset = montage(straight);
        env.assets = library(asset, straight);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        generate(group, 0.05f);
        assertFalse(out.hasAngularVelocity,
                "a clip that does not turn must not propose a turn — not even a zero one");
    }

    /** And one that does carry a heading owns it, which is Unreal's behaviour. */
    @Test
    void aClipWithAHeadingTurnsTheBody() {
        Clip spinning = turning("spinning", 0f, (float) Math.PI * 0.5f);
        Montage asset = montage(spinning);
        env.assets = library(asset, spinning);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        generate(group, 0.05f);
        assertTrue(out.hasAngularVelocity, "this one really does turn");
        assertTrue(Math.abs(out.angularYaw) > 1f, "and by a real amount, got " + out.angularYaw);
    }

    @Test
    void theClipsTravelBecomesAVelocityTurnedIntoTheBodysFacing() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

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
        // ⚠️ Two SEGMENTS, one section: the clamp in the move is per section, so reading across a
        // segment boundary — which is what a light chain cut out of one take does every stage — is
        // untouched by it. That is the distinction, and this is where it is asserted.
        Montage asset = montage(offered, declined);
        env.assets = library(asset, offered, declined);
        LayeredMoveGroup group = new LayeredMoveGroup();
        // started three quarters of the way through the first segment, at double speed
        group.add(MontageRootMotionMove.of("lib:m", 0.75f, 2f, asset, 1f));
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

    /**
     * ⚠️⚠️⚠️ <b>It stops at the edge of the section it was anchored in.</b>
     *
     * <p>The position here is linear and a montage's is not: one that reaches the end of a section
     * with nothing linked from it <b>parks</b> there and blends out, while this would walk on into
     * the next segment and carry the body by a clip nothing is playing.
     *
     * <p>Reported on the withered example's heavy — four attacks laid end to end as four sections,
     * where the clip after {@code attacka2} opens by hopping backwards: <i>"attacka2 放完后会往后退
     * 一步，为啥啊？动画里面似乎没有这个东西"</i>. It was not in the animation. It was the next one's.
     *
     * <p>⚠️ The section is read from {@link MontageRootMotionMove#startPosition}, so a move anchored
     * in the <b>second</b> section is clamped to that one — which is what a chain that continues
     * gets, because every section change re-anchors ({@code AnimationBlueprintComponent}).
     */
    @Test
    void itStopsAtTheEdgeOfTheSectionItWasAnchoredInRatherThanReadingTheNextOne() {
        Clip first = lunge("first", 4f, true);
        Clip next = lunge("next", -40f, true);   // the one that hops backwards
        Montage asset = new Montage("m", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(
                        new MontageSegment("first", 0f, 1f),
                        new MontageSegment("next", 1f, 1f)))),
                List.of(new com.lowdragmc.entitystudio.core.montage.MontageSection("a", 0f),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("b", 1f)),
                INSTANT, INSTANT, -1f, true, "", 0, Clip.NO_NOTIFIES);
        env.assets = library(asset, first, next);
        state.yaw = 180f;   // facing −z: the model's +x is the world's +x

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0.9f, 1f, asset, 1f));
        generate(group, 0.05f);
        assertEquals(4f, out.velocity.x, EPS, "inside its own section it carries the body");

        // 0.95 → 1.00: the last of section a, and not a step of section b
        generate(group, 0.05f);
        assertEquals(4f * (0.05f / 0.05f), out.velocity.x, EPS, "up to the boundary, all of it");
        // past the boundary: the mesh has parked, so the body does too
        assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, generate(group, 0.05f),
                "still overriding — a tick with no move is a tick the keys drive the body");
        assertEquals(0f, out.velocity.x, EPS, "and contributing nothing from the section it is not in");
        generate(group, 0.05f);
        assertEquals(0f, out.velocity.x, EPS);

        // the control: a move anchored IN the second section reads it, which is what a chain that
        // continued past the boundary is given
        LayeredMoveGroup continued = new LayeredMoveGroup();
        continued.add(MontageRootMotionMove.of("lib:m", 1f, 1f, asset, 1f));
        generate(continued, 0.05f);
        assertEquals(-40f, out.velocity.x, EPS, "re-anchored there, the next section is its own");
    }

    @Test
    void withoutItsAssetsItContributesNothingRatherThanStoppingTheBody() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, lasting(1f), 1f));
        assertNull(generate(group, 0.05f), "no library: no contribution");
        env.assets = library(montage(lunge("lunge", 4f, true)));   // the montage, but not its clip
        assertNull(generate(group, 0.05f), "a montage whose clips are missing offers no travel");
        assertFalse(group.isEmpty(), "and the move waits rather than ending");
    }

    @Test
    void itLastsAsLongAsTheMontageHasLeftAtItsRate() {
        Montage second = lasting(1f);
        assertEquals(1f, MontageRootMotionMove.of("m", 0f, 1f, second, 1f).duration, EPS);
        assertEquals(0.25f, MontageRootMotionMove.of("m", 0.5f, 2f, second, 1f).duration, EPS);
        assertEquals(0.4f, MontageRootMotionMove.of("m", 0.8f, -2f, second, 1f).duration, EPS, "backwards: down to the start");
        assertTrue(MontageRootMotionMove.of("m", 0.5f, 0f, second, 1f).duration < 0f, "parked: until cancelled");
        MontageRootMotionMove fresh = MontageRootMotionMove.of("m", 0f, 1f, second, 1f);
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
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        state.yaw = 180f;   // facing −z: the model's +x is the world's +x

        LayeredMoveGroup full = new LayeredMoveGroup();
        full.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        generate(full, 0.05f);
        assertEquals(4f, out.velocity.x, EPS);

        LayeredMoveGroup quarter = new LayeredMoveGroup();
        quarter.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 0.25f));
        generate(quarter, 0.05f);
        assertEquals(1f, out.velocity.x, EPS, "a prefab drawn at a quarter size travels a quarter as far");
    }

    @Test
    void itRoundTripsThroughTheWireWithItsProgress() {
        LayeredMoveGroup group = new LayeredMoveGroup();
        MontageRootMotionMove move = MontageRootMotionMove.of("lib:m", 0.25f, 1.5f, lasting(2f), 0.75f);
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
        MontageRootMotionMove move = MontageRootMotionMove.of("lib:m", 0f, 1f, lasting(1f), 1f);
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

    /**
     * ⚠️⚠️⚠️ <b>The move is the montage's dependant</b> — Unreal's
     * {@code FLayeredMove_AnimRootMotion::GenerateMove} opens by asking the mesh whether its montage
     * is still playing and ends itself when it is not ({@code AnimRootMotionLayeredMove.cpp:42-64}).
     *
     * <p>Without it a move outlives its montage whenever the cancel that was meant to end it does not
     * arrive, or arrives late, or names something else — and a body carried by travel nobody is
     * animating is the drift a player reports as an attack they walked through.
     */
    @Test
    void aMoveWhoseMontageIsNoLongerPlayingEndsItselfWithNobodyCancellingIt() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        MontagePlayer montages = player(lunge);
        env.montages = montages;
        montages.play(asset, "lib:m", 1f, 0f, true);

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        state.yaw = 180f;   // facing −z: the model's +x is the world's +x
        generate(group, 0.05f);
        assertEquals(4f, out.velocity.x, EPS, "while the montage plays, its travel carries the body");

        // cut in its own cancel window, the way a combo cuts the swing before it: nothing tells the
        // move, because the thing that would have is a message on its way to somebody else's machine
        montages.stop(0.2f, asset);
        generate(group, 0.05f);
        assertEquals(4f, out.velocity.x, EPS, "a montage blending out still carries the body");
        assertFalse(group.isEmpty());

        drain(montages);
        assertNull(generate(group, 0.05f), "and once it has gone, no contribution");
        generate(group, 0.05f);
        assertTrue(group.isEmpty(), "the move ended itself, with nobody having cancelled it");
    }

    /**
     * ⚠️⚠️ The other side of it, and the reason this is not simply Unreal's line transcribed.
     *
     * <p>Unreal queues the move in the same call that played the montage and only when it started, so
     * "no montage" there can only ever mean "it has ended". Ours is queued from the owner's
     * <b>request</b>, and on the server that request and the montage's own RPC are two messages: the
     * travel can be installed a tick before the montage it belongs to exists here. A check without
     * this would delete every predicted montage's travel on the server, one tick after it arrived.
     */
    @Test
    void itWaitsForAMontageThatHasNotReachedThisSideYetRatherThanEnding() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        MontagePlayer montages = player(lunge);
        env.montages = montages;   // resolving, but playing nothing yet

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        state.yaw = 180f;
        generate(group, 0.05f);
        assertEquals(4f, out.velocity.x, EPS, "it carries the body from the tick it was asked to");
        assertFalse(group.isEmpty(), "and waits for the montage rather than ending on its absence");

        montages.play(asset, "lib:m", 1f, 0.05f, true);
        generate(group, 0.05f);
        assertFalse(group.isEmpty());
        assertEquals(4f, out.velocity.x, EPS);
    }

    /**
     * ⚠️⚠️⚠️ A replayed tick may not ask. The mover is put back to how it was at tick N and re-run,
     * but the <b>montages are where they are now</b> — so the question answers for the present, and a
     * move that was alive at N would be deleted by every correction that replayed past it. Unreal
     * guards the same read with {@code !TimeStep.bIsResimulating}.
     */
    @Test
    void aReplayedTickDoesNotEndTheMoveOnAMontageThatHasSinceStopped() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        MontagePlayer montages = player(lunge);
        env.montages = montages;
        montages.play(asset, "lib:m", 1f, 0f, true);

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        state.yaw = 180f;
        generate(group, 0.05f);
        montages.stop(0.2f, asset);
        drain(montages);

        env.resimulating = true;
        assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, generate(group, 0.05f));
        assertEquals(4f, out.velocity.x, EPS, "the replayed tick carries the body as the first run did");
        generate(group, 0.05f);
        assertFalse(group.isEmpty(), "and the replay has not ended a move the original run kept");

        // ⚠️ The control, in the same fixture: it is the flag keeping this move alive and not some
        // accident of the montage still being findable — the tick after the replay ends it.
        env.resimulating = false;
        assertNull(generate(group, 0.05f));
        generate(group, 0.05f);
        assertTrue(group.isEmpty(), "the first tick that is not a replay ends it");
    }

    /**
     * ⚠️ A mover whose tree plays no montages at all — a flying sword, every test above this one —
     * keeps its travel. "Nothing to ask" is not "it has ended"; Unreal ends the move in that case,
     * because a Mover component with no skeletal mesh has no business running a montage's root
     * motion, while here the travel can be queued by a request against a library alone.
     */
    @Test
    void withNoMontagePlayerToAskTheTravelIsLeftAlone() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        state.yaw = 180f;
        for (int tick = 0; tick < 4; tick++) {
            generate(group, 0.05f);
        }
        assertFalse(group.isEmpty());
        assertEquals(4f, out.velocity.x, EPS);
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
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        ModeTable modes = new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .starting(MovementModes.WALKING);

        MoveState carried = new MoveState();
        carried.modeId = MovementModes.FALLING;    // stepped off the ledge
        carried.yaw = 180f;                        // facing −z: the model's +x is the world's +x
        carried.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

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
