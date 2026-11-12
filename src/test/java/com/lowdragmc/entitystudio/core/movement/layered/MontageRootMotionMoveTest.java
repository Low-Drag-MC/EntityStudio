package com.lowdragmc.entitystudio.core.movement.layered;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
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
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link MontageRootMotionMove}: a montage's travel as the solver sees it (doc 24 §4.4). */
class MontageRootMotionMoveTest {

    private static final float EPS = 1e-4f;
    private static final MontageBlend INSTANT = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    /** A 1 s clip whose root travels {@code x} along +x, offered as root motion or not. */
    static Clip lunge(String name, float x, boolean offered) {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, x, 0f, 0f
                });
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
        return new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", segments)),
                Montage.defaultSections(),
                INSTANT,
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
    }

    /**
     * A montage {@code seconds} long that travels nowhere — for the call sites that only care how
     * long the asset is, which is what {@link MontageRootMotionMove#of} reads it for.
     */
    static Montage lasting(float seconds) {
        Track still =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, seconds}, new float[] {
                    0f, 0f, 0f, 0f, 0f, 0f
                });
        return montage(
                new Clip("filler", seconds, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(still, 1f)));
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
        return group.generate(
                        state, input, env, settings, new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out)
                ? out.mixMode
                : null;
    }

    /** A clip that travels and also turns, as the importer lifts a root that turns ({@code GltfImporter.extractHeading}). */
    static Clip turning(String name, float x, float yawRadians) {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, x, 0f, 0f
                });
        float half = yawRadians * 0.5f;
        Track spin = new Track("root", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0f, 0f, 1f, 0f, (float) Math.sin(half), 0f, (float) Math.cos(half)
        });
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, spin, 1f))
                .withRootMotionEnabled(true);
    }

    /**
     * ⭐⭐⭐ <b>A montage owns the body's facing for as long as it plays — even when its animation
     * does not turn at all.</b>
     *
     * <p>This is how "the camera cannot steer my character in the middle of an attack" is
     * expressed, and it has no switch in Unreal because it does not need one: the extraction
     * returns a whole transform, a clip that does not rotate yields a <b>zero</b> angular velocity,
     * and an override's angular velocity is taken whole by the mixer
     * ({@code MovementMixer.cpp:80-92}). So the mode's turn is replaced by nothing, and the body
     * holds its heading.
     *
     * <p>⚠️⚠️ This assertion is the <b>opposite</b> of the one that stood here, which required a
     * clip with no heading to propose nothing so that the mode kept turning. That was a workaround
     * for the other half being missing — the move produced no angular velocity at all then — and
     * it is what made the feature above impossible. See the note in {@code generateMove}.
     */
    @Test
    void aMontageHoldsTheFacingEvenWhenItsClipDoesNotTurn() {
        Clip straight = lunge("straight", 4f, true);
        Montage asset = montage(straight);
        env.assets = library(asset, straight);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        generate(group, 0.05f);
        assertTrue(
                out.hasAngularVelocity,
                "the montage must claim the turning, or nothing can stop the camera steering it");
        assertEquals(
                0f, out.angularYaw, 1e-4f, "and what it claims is no turn at all, because its animation does not turn");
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
        // ⚠️ And that the turn is an ANIMATION's. This move is the only thing that says so, and it
        // is the one thing SharedSettings.characterMovement().allowTurnDuringRootMotion tests for — unmarked, the
        // opt-in
        // that lets a player keep steering during an attack would be about a kind of move that
        // never occurs, and would silently do nothing with every assertion above still green.
        assertTrue(out.angularIsRootMotion, "and it came out of a clip");
    }

    /**
     * ⭐⭐⭐ <b>A clip that turns as it travels carries the body along the root's own path</b> —
     * straight, when the root went straight while it turned.
     *
     * <p>⚠️ The travel is in the heading the clip has turned the body to so far, as Unreal extracts
     * it ({@code AnimSequence.cpp:1653}). Taken in the clip's space instead, the facing it is turned
     * by already holds every degree turned so far, and the lunge comes out an arc — a quarter turn
     * puts it three blocks from here. That arc was hf_man's finisher going backwards through its spin
     * and missing what it was swung at.
     */
    @Test
    void aClipThatTurnsAsItTravelsCarriesTheBodyAlongTheRootsOwnPath() {
        Clip lunge = turning("turning_lunge", 4f, (float) Math.PI * 0.5f);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        state.yaw = 180f; // facing −z: the model's +x is the world's +x

        for (int i = 0; i < 20; i++) {
            generate(group, 0.05f);
            env.position.add(new Vector3f(out.velocity).mul(0.05f));
            state.yaw += out.angularYaw * 0.05f;
        }

        assertEquals(4f, env.position.x, 1e-3, "four blocks straight ahead, as the root went: " + env.position);
        assertEquals(0f, env.position.z, 1e-3, "and not off to one side");
        assertEquals(90f, state.yaw, 1e-2, "turned the quarter turn the clip turns");
    }

    /**
     * And across a segment boundary: travel after a turn is in the heading the turn left — Unreal's
     * {@code FRootMotionMovementParams::Accumulate} ({@code AnimationAsset.h:744}), which is what a
     * warp window reading ahead over several segments gets.
     */
    @Test
    void travelAfterATurnIsInTheHeadingTheTurnLeft() {
        Clip spin = turning("spin", 0f, (float) Math.PI * 0.5f);
        Clip walk = lunge("walk", 2f, true);
        float[] travel = new float[4];

        com.lowdragmc.entitystudio.core.montage.MontageRootMotion.accumulate(
                montage(spin, walk), index -> index == 0 ? spin : walk, 0f, 2f, travel, new Vector3f());

        // the walk's +x, a quarter turn about +y on: the heading the range started in sees it as −z
        assertEquals(0f, travel[0], EPS);
        assertEquals(-2f, travel[2], EPS);
        assertEquals(Math.PI * 0.5, travel[3], 1e-4);
    }

    /** An in-place clip offering root motion owns the velocity and asks for none: the body stands where it is. */
    @Test
    void anInPlaceClipThatOffersRootMotionHoldsTheBodyStill() {
        Clip stance = new Clip("stance", 1f, false, new Track[0], Clip.NO_NOTIFIES, null).withRootMotionEnabled(true);
        Montage asset = montage(stance);
        env.assets = library(asset, stance);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        assertEquals(MoveMixMode.OVERRIDE_ALL, generate(group, 0.05f));
        assertEquals(0f, out.velocity.x, EPS);
        assertEquals(0f, out.velocity.z, EPS);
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
        assertEquals(MoveMixMode.OVERRIDE_ALL, generate(group, 0.05f));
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
        state.yaw = 180f; // facing −z: the model's +x is the world's +x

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
        assertEquals(MoveMixMode.OVERRIDE_ALL, generate(group, 0.05f));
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
        Clip next = lunge("next", -40f, true); // the one that hops backwards
        Montage asset = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        "DefaultSlot",
                        List.of(new MontageSegment("first", 0f, 1f), new MontageSegment("next", 1f, 1f)))),
                List.of(
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("a", 0f),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("b", 1f)),
                INSTANT,
                INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        env.assets = library(asset, first, next);
        state.yaw = 180f; // facing −z: the model's +x is the world's +x

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0.9f, 1f, asset, 1f));
        generate(group, 0.05f);
        assertEquals(4f, out.velocity.x, EPS, "inside its own section it carries the body");

        // 0.95 → 1.00: the last of section a, and not a step of section b
        generate(group, 0.05f);
        assertEquals(4f * (0.05f / 0.05f), out.velocity.x, EPS, "up to the boundary, all of it");
        // past the boundary: the mesh has parked, so the body does too
        assertEquals(
                MoveMixMode.OVERRIDE_ALL,
                generate(group, 0.05f),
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
        env.assets = library(montage(lunge("lunge", 4f, true))); // the montage, but not its clip
        assertNull(generate(group, 0.05f), "a montage whose clips are missing offers no travel");
        assertFalse(group.isEmpty(), "and the move waits rather than ending");
    }

    @Test
    void itLastsAsLongAsTheMontageHasLeftAtItsRate() {
        Montage second = lasting(1f);
        assertEquals(1f, MontageRootMotionMove.of("m", 0f, 1f, second, 1f).duration, EPS);
        assertEquals(0.25f, MontageRootMotionMove.of("m", 0.5f, 2f, second, 1f).duration, EPS);
        assertEquals(
                0.4f,
                MontageRootMotionMove.of("m", 0.8f, -2f, second, 1f).duration,
                EPS,
                "backwards: down to the start");
        assertTrue(MontageRootMotionMove.of("m", 0.5f, 0f, second, 1f).duration < 0f, "parked: until cancelled");
        MontageRootMotionMove fresh = MontageRootMotionMove.of("m", 0f, 1f, second, 1f);
        // Unreal's: the whole velocity, height included — a mode that owns its height gets it back
        assertSame(MoveMixMode.OVERRIDE_ALL, fresh.mixMode);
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
        state.yaw = 180f; // facing −z: the model's +x is the world's +x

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
        assertEquals(
                0.15f,
                back.elapsed,
                EPS,
                "elapsed too — a move that forgets its progress restarts on every correction");
        assertEquals((2f - 0.25f) / 1.5f, back.duration, EPS, "and how long it has left, which is what expires it");
        assertEquals(3, back.priority);
        assertSame(MoveMixMode.OVERRIDE_ALL, back.mixMode);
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

    /** Every tick's velocity × dt, added up: how far this move actually carried the body. */
    private float travelOver(LayeredMoveGroup group, int ticks, float dt) {
        float total = 0f;
        for (int tick = 0; tick < ticks; tick++) {
            total += generate(group, dt) == null ? 0f : out.velocity.x * dt;
        }
        return total;
    }

    /**
     * ⭐⭐⭐ <b>The mesh's montage may not change the travel by so much as one tick.</b> This is the
     * regression test for the reported "翻滚完会闪回一段距离", and for the reason it was a reported bug
     * rather than an arithmetic one.
     *
     * <p>The move used to ask the body's {@code MontagePlayer}, every tick, whether its montage was
     * still there, and end itself when it was not. That is Unreal's <i>game-thread</i> variant
     * ({@code AnimRootMotionLayeredMove.cpp:42-64}) and Unreal can afford it: there the montage and
     * the move are queued in one call on one machine. Here the same question has a different answer
     * on each copy of the entity — <b>a client advances its montages on the frame and a server on
     * the tick</b> — so one end ran one tick of root motion the other did not and the server
     * corrected the owner for the difference. On master, measured with {@code /es movelog}: two
     * rolls, two corrections, <b>0.243 of a block each</b>, which is exactly one tick of this
     * travel.
     *
     * <p>So the two runs below differ in nothing except what the mesh is doing, and they have to
     * agree <b>exactly</b> — not within a tolerance, because the whole failure is one tick and a
     * tolerance that admitted one tick would admit the bug.
     */
    @Test
    void theTravelIsTheSameWhateverTheMeshsMontageIsDoing() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        state.yaw = 180f; // facing −z: the model's +x is the world's +x

        // the server's copy: its montage is still on the mesh all the way through
        MontagePlayer keeps = player(lunge);
        keeps.play(asset, "lib:m", 1f, 0f, true);
        env.montages = keeps;
        LayeredMoveGroup onServer = new LayeredMoveGroup();
        onServer.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        float server = travelOver(onServer, 4, 0.05f);

        // the client's: the same four ticks, but its montage was let go a tick and a half in
        MontagePlayer loses = player(lunge);
        loses.play(asset, "lib:m", 1f, 0f, true);
        env.montages = loses;
        LayeredMoveGroup onClient = new LayeredMoveGroup();
        onClient.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        generate(onClient, 0.05f);
        loses.stop(0.2f, asset);
        drain(loses);
        float client = 0.05f * 4f + travelOver(onClient, 3, 0.05f);

        assertEquals(
                server,
                client,
                0f,
                () -> "one tick of this travel is 0.2 of a block and that is the whole bug: " + server + " against "
                        + client);
        assertFalse(onClient.isEmpty(), "and the mesh losing its montage did not end the move");
    }

    /**
     * ⭐⭐⭐ <b>A replay reproduces the run it is replaying</b>, which is the entire contract a
     * layered move exists to keep — and the one the mesh poll could not, because the mover is put
     * back to tick N while the montages are where the <i>present</i> left them.
     *
     * <p>It was guarded by answering "still there" whenever {@code env.resimulating}, which made the
     * replay differ in the other direction: a tick the first run had ended produced a full tick of
     * travel on the re-run. Same one-tick divergence, same correction, harder to see.
     *
     * <p>Replayed through {@link LayeredMoveGroup#write}/{@code read} rather than by re-running the
     * same objects: a snapshot is bytes, and anything a move kept in a field the wire does not carry
     * is exactly what a replay loses.
     */
    @Test
    void aReplayedTickProducesExactlyTheTravelTheFirstRunDid() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        state.yaw = 180f;
        MontagePlayer montages = player(lunge);
        env.montages = montages;
        montages.play(asset, "lib:m", 1f, 0f, true);

        LayeredMoveGroup live = new LayeredMoveGroup();
        live.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        generate(live, 0.05f); // tick N−1, and the snapshot is taken after it
        ESStateBytes snapshot = new ESStateBytes(64);
        live.write(snapshot);

        // ⚠️ The montage goes BEFORE the run that is replayed, not after it. That is what gives this
        // test teeth: the old code ended the move here and then, on the re-run, did not — so the two
        // numbers below were 0 and 0.6. Drained after the snapshot, so the snapshot is honest about
        // what tick N started from.
        montages.stop(0.2f, asset);
        drain(montages);
        float firstRun = travelOver(live, 3, 0.05f); // ticks N, N+1, N+2 as they happened

        LayeredMoveGroup replayed = new LayeredMoveGroup();
        replayed.read(ESStateBytes.reading(snapshot.toByteArray()));
        env.resimulating = true;
        float replay = travelOver(replayed, 3, 0.05f);

        assertEquals(
                firstRun,
                replay,
                0f,
                () -> "the replay must land where the first run did: " + firstRun + " against " + replay);
    }

    /**
     * ⚠️⚠️ <b>What ends it now</b>: an exit that names a tick, and nothing else. Both ends and every
     * replay of that tick honour the same one, which is what
     * {@code MovementComponent.applyMontageRequest} is for.
     *
     * <p>The montage going away is deliberately <i>not</i> an ending — see above — so this also
     * pins the other half: a move whose exit never arrives is bounded by {@link LayeredMove#duration},
     * the asset's remaining length, rather than running for ever.
     */
    @Test
    void itEndsOnAnExitThatNamesItsTickAndOnTheAssetRunningOut() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        state.yaw = 180f;

        LayeredMoveGroup group = new LayeredMoveGroup();
        MontageRootMotionMove move = MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f);
        group.add(move);
        generate(group, 0.05f);
        assertEquals(4f, out.velocity.x, EPS);
        assertTrue(group.cancel(move), "the exit takes the travel with it");
        assertNull(generate(group, 0.05f));
        assertTrue(group.isEmpty());

        // and with no exit at all: the asset is one second long, so twenty ticks of it and no more
        LayeredMoveGroup unattended = new LayeredMoveGroup();
        unattended.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));
        for (int tick = 0; tick < 20; tick++) {
            assertFalse(unattended.isEmpty(), "still carrying at tick " + tick);
            generate(unattended, 0.05f);
        }
        generate(unattended, 0.05f);
        assertTrue(unattended.isEmpty(), "the asset ran out and took the move with it");
    }

    /**
     * ⚠️ A mover whose tree plays no montages at all — a flying sword, every test above this one —
     * carries its travel exactly as one with a mesh does. There is nothing to ask any more, and this
     * says so: the two fixtures differ only in {@code env.montages} and produce the same distance.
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
     * ⚠️ Falling's downgrade through the <b>real solver with the real move</b>: the move is
     * {@code OVERRIDE_ALL}, and the falling mode's {@code Mover.SkipVerticalAnimRootMotion} is what
     * hands the vertical back. {@code MoveSolverTest} proves the downgraded mode with a hand-built
     * {@code LinearVelocityMove} and everything else in this file proves this move's arithmetic
     * with no solver anywhere — so nothing joined the two, and a montage move that overrode a fall
     * would pass in both files.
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
        ModeTable modes =
                new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);

        MoveState carried = new MoveState();
        carried.modeId = MovementModes.FALLING; // stepped off the ledge
        carried.yaw = 180f; // facing −z: the model's +x is the world's +x
        carried.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        MoveState bare = new MoveState(); // the same body, off the same ledge, no montage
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
        assertEquals(
                bare.velocity.y,
                carried.velocity.y,
                0f,
                "and the mode's gravity came through untouched, to the last bit");
        assertTrue(carried.velocity.y < 0f, "which is a fall and not a zero: " + carried.velocity.y);
    }

    /**
     * ⭐⭐⭐ <b>The camera cannot steer a body that is playing a montage.</b> The whole feature, in
     * the real solver, against a control that has no montage and does turn.
     *
     * <p>A body told to face 90° away turns there at its turn rate — unless a montage is carrying
     * it, in which case the montage's own turn is what the mixer takes, and the facing does not
     * move. <b>This is the default</b>; the test below is the same thing with
     * {@link SharedSettings#allowTurnDuringRootMotion} on.
     *
     * <p>⚠️ Against a <b>control body</b> rather than a threshold, and for the reason the test
     * above gives: "the yaw did not change" is also what a test that forgot to ask for a turn
     * reports, and only a second body doing the turning tells the two apart.
     */
    @Test
    void aBodyCarriedByAMontageDoesNotTurnTowardsWhatItIsAskedToFace() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);

        MoveState carried = new MoveState();
        carried.modeId = MovementModes.WALKING;
        carried.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        MoveState bare = new MoveState();
        bare.modeId = MovementModes.WALKING;

        MoveSolver.Scratch carriedScratch = new MoveSolver.Scratch();
        MoveSolver.Scratch bareScratch = new MoveSolver.Scratch();
        for (int tick = 0; tick < 4; tick++) {
            MoveSolver.step(carried, facing(90f), env, settings, modes, new OpenAir(), carriedScratch);
            MoveSolver.step(bare, facing(90f), new MoveEnv(), settings, modes, new OpenAir(), bareScratch);
        }

        assertTrue(
                Math.abs(bare.yaw) > 10f, "the control must really have turned, or this proves nothing: " + bare.yaw);
        assertEquals(0f, carried.yaw, EPS, "and the body under the montage must not have moved its facing at all");
    }

    /**
     * ⭐⭐⭐ <b>And with the switch on, it does turn — while still being carried.</b>
     * {@link SharedSettings#allowTurnDuringRootMotion}, Unreal's
     * {@code bAllowPhysicsRotationDuringAnimRootMotion}.
     *
     * <p>Both halves asserted, because either one alone is satisfied by a bug. A body that turns
     * but has stopped being carried is a montage that lost its override; a body that is carried but
     * does not turn is the switch doing nothing. The pair is the feature.
     *
     * <p>⚠️⚠️ <b>And the travel follows the new facing</b>, which is the half nobody would think to
     * ask about: the clip's displacement is in model space and is rotated into the world by the
     * <i>live</i> body yaw every tick ({@code generateMove}), so a lunge steered halfway through
     * lands where the body now points rather than where it started. That is what makes the switch
     * usable rather than merely true — and it is the same thing Unreal gets from applying root
     * motion to an already-rotated component.
     */
    @Test
    void allowingTurningDuringRootMotionLetsTheCameraSteerTheLungeItIsStillBeingCarriedBy() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        settings.characterMovement().allowTurnDuringRootMotion = true;

        MoveState steered = new MoveState();
        steered.modeId = MovementModes.WALKING;
        steered.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        for (int tick = 0; tick < 4; tick++) {
            MoveSolver.step(steered, facing(90f), env, settings, modes, new OpenAir(), scratch);
        }

        assertTrue(Math.abs(steered.yaw) > 10f, "the camera got to steer it, got " + steered.yaw);
        assertTrue(
                steered.velocity.length() > 3.5f,
                "and the montage is still carrying it at the clip's speed, got " + steered.velocity.length());
        assertTrue(
                Math.abs(steered.velocity.x) > 0.5f && Math.abs(steered.velocity.z) > 0.5f,
                "and that carry followed the new facing rather than the old one, got " + steered.velocity);
    }

    /**
     * ⭐⭐⭐ <b>A play locked to its animation is not steered, where the mover would let every other
     * one be</b> — {@link RootMotionTurn#LOCKED}, the Wither Queen's ultimate on a body whose attacks
     * the camera aims. Against a control that is the same play under the mover's own setting, which
     * does turn: without it, "the facing did not move" is also what a test that forgot to ask reports.
     */
    @Test
    void aPlayLockedToItsAnimationIsNotSteeredWhereTheMoverLetsOthersBe() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        settings.characterMovement().allowTurnDuringRootMotion = true;

        MoveState locked = new MoveState();
        locked.modeId = MovementModes.WALKING;
        locked.layered.add(MontageRootMotionMove.of(
                "lib:m", 0f, 1f, asset, 1f, new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.LOCKED)));
        MoveState steered = new MoveState();
        steered.modeId = MovementModes.WALKING;
        steered.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f, RootMotionMix.DEFAULT));

        MoveSolver.Scratch lockedScratch = new MoveSolver.Scratch();
        MoveSolver.Scratch steeredScratch = new MoveSolver.Scratch();
        for (int tick = 0; tick < 4; tick++) {
            MoveSolver.step(locked, facing(90f), env, settings, modes, new OpenAir(), lockedScratch);
            MoveSolver.step(steered, facing(90f), env, settings, modes, new OpenAir(), steeredScratch);
        }

        assertTrue(Math.abs(steered.yaw) > 10f, "the control, under the mover's setting, turned: " + steered.yaw);
        assertEquals(0f, locked.yaw, EPS, "the locked play did not move its facing");
        assertTrue(locked.velocity.length() > 3.5f, "while still carrying the body, got " + locked.velocity.length());
    }

    /** ⭐ And the other way: a play that allows it is steered on a mover that does not. */
    @Test
    void aPlayAllowedToTurnIsSteeredWhereTheMoverWouldNotBe() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        env.assets = library(asset, lunge);
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        assertFalse(settings.characterMovement().allowTurnDuringRootMotion, "the mover says no");

        MoveState allowed = new MoveState();
        allowed.modeId = MovementModes.WALKING;
        allowed.layered.add(MontageRootMotionMove.of(
                "lib:m", 0f, 1f, asset, 1f, new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.ALLOWED)));

        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        for (int tick = 0; tick < 4; tick++) {
            MoveSolver.step(allowed, facing(90f), env, settings, modes, new OpenAir(), scratch);
        }
        assertTrue(Math.abs(allowed.yaw) > 10f, "the play let the camera steer it, got " + allowed.yaw);
        assertTrue(allowed.velocity.length() > 3.5f, "still carried, got " + allowed.velocity.length());
    }

    /**
     * The play's mix and turn go wherever the move goes — the wire, a save, a rollback's copy — and a
     * move saved before a play had a turn to say reads as the mover's setting.
     */
    @Test
    void aPlaysMixTravelsWithItsMove() {
        Clip lunge = lunge("lunge", 4f, true);
        Montage asset = montage(lunge);
        MontageRootMotionMove move = MontageRootMotionMove.of(
                "lib:m",
                0.25f,
                1f,
                asset,
                1f,
                new RootMotionMix(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, RootMotionTurn.LOCKED));

        ESStateBytes out = new ESStateBytes(64);
        move.write(out);
        byte[] bytes = out.toByteArray();
        MontageRootMotionMove back = new MontageRootMotionMove();
        back.read(ESStateBytes.reading(bytes));
        assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, back.mixMode);
        assertEquals(RootMotionTurn.LOCKED, back.turn);

        MontageRootMotionMove copy = (MontageRootMotionMove) move.copy();
        assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, copy.mixMode);
        assertEquals(RootMotionTurn.LOCKED, copy.turn);

        // the turn is the frame's last byte: without it, the frame is what an older build wrote
        MontageRootMotionMove old = new MontageRootMotionMove();
        old.read(ESStateBytes.reading(java.util.Arrays.copyOf(bytes, bytes.length - 1)));
        assertEquals(RootMotionTurn.MOVER_SETTING, old.turn);
        assertEquals(0.25f, old.startPosition, EPS, "and the rest of it reads as it was");
    }

    /** A 1 s clip whose root climbs {@code y}, as an import that lifts the height makes it. */
    static Clip leap(String name, float y) {
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, 0f, y, 0f
                });
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    /**
     * ⭐ <b>A montage whose clips climb overrides everything</b>, Unreal's
     * {@code FLayeredMove_AnimRootMotion}: its height is the body's, for the mode to keep or give
     * back.
     */
    @Test
    void aMontageWhoseClipsClimbCarriesTheHeight() {
        Clip leap = leap("leap", 2f);
        Montage asset = montage(leap);
        env.assets = library(asset, leap);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        assertEquals(MoveMixMode.OVERRIDE_ALL, generate(group, 0.05f), "its height is the body's");
        assertEquals(2f, out.velocity.y, EPS, "at the clip's own rate");
    }

    /** A 1 s climb in a montage that blends itself out over a quarter of a second at its end. */
    private static Montage blendingOutAfter(
            Clip clip, List<com.lowdragmc.entitystudio.core.montage.MontageSection> sections) {
        return new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        "DefaultSlot",
                        List.of(new MontageSegment(clip.name(), 0f, 1f), new MontageSegment(clip.name(), 1f, 1f)))),
                sections,
                INSTANT,
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
    }

    /**
     * ⚠️ <b>The height goes back to the mode when the montage blends itself out</b> — Unreal's
     * simulation-driven move, from the position alone ({@code AnimRootMotionLayeredMove.cpp:345-412}):
     * the end less the blend-out time. Where the montage ends is the end of a section nothing
     * follows; a section linked on to the next does not end it. A cut does not either.
     */
    @Test
    void theHeightGoesBackAsTheMontageBlendsItselfOutAndNotBefore() {
        Clip leap = leap("leap", 2f);
        Montage ends = blendingOutAfter(
                leap,
                List.of(
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("a", 0f, ""),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("b", 1f, "")));
        env.assets = library(ends, leap);
        LayeredMoveGroup group = new LayeredMoveGroup();
        MontageRootMotionMove move = MontageRootMotionMove.of("lib:m", 0f, 1f, ends, 1f);
        group.add(move);
        for (int tick = 1; tick <= 20; tick++) {
            MoveMixMode mix = generate(group, 0.05f);
            if (tick <= 14) {
                assertEquals(MoveMixMode.OVERRIDE_ALL, mix, "playing, at tick " + tick);
            } else if (tick >= 16) {
                assertEquals(
                        MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY,
                        mix,
                        "inside the last quarter second of a section nothing follows, at tick " + tick);
            }
            if (tick == 5) {
                move.cutAfter(10f); // a long fade, so the move outlives the twenty ticks
            }
        }

        Montage continues = blendingOutAfter(
                leap,
                List.of(
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("a", 0f, "b"),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("b", 1f, "")));
        env.assets = library(continues, leap);
        LayeredMoveGroup linked = new LayeredMoveGroup();
        linked.add(MontageRootMotionMove.of("lib:m", 0f, 1f, continues, 1f));
        for (int tick = 1; tick <= 20; tick++) {
            assertEquals(
                    MoveMixMode.OVERRIDE_ALL,
                    generate(linked, 0.05f),
                    "a section linked on does not end the montage, at tick " + tick);
        }
    }

    /**
     * ⚠️ And whatever the play's own mix mode was: Unreal's simulation-driven move sets it
     * unconditionally there ({@code AnimRootMotionLayeredMove.cpp:409-412}), an additive play's too.
     */
    @Test
    void aPlayOfAnotherMixModeHandsTheHeightBackAsItBlendsOutToo() {
        Clip leap = leap("leap", 2f);
        Montage ends = blendingOutAfter(
                leap,
                List.of(
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("a", 0f, ""),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("b", 1f, "")));
        env.assets = library(ends, leap);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(MontageRootMotionMove.of(
                "lib:m",
                0f,
                1f,
                ends,
                1f,
                new RootMotionMix(MoveMixMode.ADDITIVE_VELOCITY, RootMotionTurn.MOVER_SETTING)));
        for (int tick = 1; tick <= 20; tick++) {
            MoveMixMode mix = generate(group, 0.05f);
            if (tick <= 14) {
                assertEquals(MoveMixMode.ADDITIVE_VELOCITY, mix, "the play's own, at tick " + tick);
            } else if (tick >= 16) {
                assertEquals(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, mix, "blending out, at tick " + tick);
            }
        }
    }

    /**
     * A floor at the height the body starts from: it may rise off it, and cannot sink through it —
     * and, when it {@code canBeLookedFor}, it answers a floor check as the world does.
     */
    private static final class FloorAtStart implements MoveExecutor {
        final boolean canBeLookedFor;
        float height;
        float peak;

        FloorAtStart(boolean canBeLookedFor) {
            this.canBeLookedFor = canBeLookedFor;
        }

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            float dy = Math.max(delta.y, -height);
            out.moved.set(delta.x, dy, delta.z);
            height += dy;
            peak = Math.max(peak, height);
            out.verticalCollision = dy > delta.y;
            out.onGround = height <= 1e-4f;
        }

        @Override
        public float floorBelow(float maxDistance) {
            return canBeLookedFor && height <= maxDistance ? height : Float.POSITIVE_INFINITY;
        }
    }

    /**
     * ⭐⭐ <b>The same climbing montage, in the two modes it meets</b>, through the real solver. In
     * flight the body goes up with it. Walking takes the height and then puts the body back on the
     * floor it finds within its sweep distance — Unreal's walking ({@code WalkingMode.cpp:265-283}) —
     * so it stays walking on the ground; the control, a world in which no floor can be looked for,
     * is what walking without the floor check would do: leave the ground on the montage's say-so.
     */
    @Test
    void aClimbingMontageLiftsAFlierAndLeavesAWalkerOnItsFloor() {
        Clip leap = leap("leap", 2f);
        Montage asset = montage(leap);
        env.assets = library(asset, leap);

        ModeTable modes = MovementModes.character(new ModeTable());
        MoveState flier = new MoveState();
        flier.modeId = MovementModes.FLYING;
        flier.modeRequested = true; // put there by the game, as Queue Next Mode does
        flier.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        MoveState walker = new MoveState();
        walker.modeId = MovementModes.WALKING;
        walker.block(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE)
                .land(1f);
        walker.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        MoveState control = new MoveState();
        control.modeId = MovementModes.WALKING;
        control.block(com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock.TYPE)
                .land(1f);
        control.layered.add(MontageRootMotionMove.of("lib:m", 0f, 1f, asset, 1f));

        MoveSolver.Scratch a = new MoveSolver.Scratch();
        MoveSolver.Scratch b = new MoveSolver.Scratch();
        MoveSolver.Scratch c = new MoveSolver.Scratch();
        FloorAtStart walkerFloor = new FloorAtStart(true);
        FloorAtStart controlFloor = new FloorAtStart(false);
        boolean walkerLeft = false;
        boolean controlLeft = false;
        for (int tick = 0; tick < 10; tick++) {
            MoveSolver.step(flier, new MoveInput(), env, settings, modes, new OpenAir(), a);
            MoveSolver.step(walker, new MoveInput(), env, settings, modes, walkerFloor, b);
            MoveSolver.step(control, new MoveInput(), env, settings, modes, controlFloor, c);
            walkerLeft |= !MovementModes.WALKING.equals(walker.modeId) || walkerFloor.height > 1e-4f;
            controlLeft |= !MovementModes.WALKING.equals(control.modeId) || controlFloor.height > 1e-4f;
        }

        assertEquals(MovementModes.FLYING, flier.modeId, "the flier is still flying");
        assertEquals(1f, (float) flier.locationY(), 1e-3f, "and half a second of a 2 b/s climb is a block up");
        assertFalse(walkerLeft, "the walker ended every tick walking, on the floor it started on");
        assertTrue(
                walkerFloor.peak > 0.05f,
                "having taken the height and been put back, not ignored it: " + walkerFloor.peak);
        assertTrue(controlLeft, "the control, whose floor cannot be looked for, left it");
    }

    /** Asked to face {@code yaw}, and pushing forward so the mode has something to do. */
    private static MoveInput facing(float yaw) {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);
        com.lowdragmc.entitystudio.core.movement.Orientation.forward(yaw, 0f, input.orientationIntent);
        return input;
    }
}
