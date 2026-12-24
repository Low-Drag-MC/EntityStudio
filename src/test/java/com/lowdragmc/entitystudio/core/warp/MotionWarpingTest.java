package com.lowdragmc.entitystudio.core.warp;

import static com.lowdragmc.entitystudio.core.warp.WarpFixtures.EPS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.InstantNotify;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link MotionWarping}: the scan, the phases, the listener, and the state on the wire. */
class MotionWarpingTest {

    private static SkewWarpModifier skew(String target) {
        return SkewWarpModifier.builder()
                .warpTargetName(target)
                .warpRotation(false)
                .build();
    }

    /**
     * What the montage editor's preview travels by. A Root Motion Scale window multiplies the travel under it and
     * nothing else, so the range is broken at its edges: scaling a whole scrub because it touches a window would move
     * the body by a distance no play of the montage produces.
     */
    @Test
    void aScaleWindowStretchesOnlyTheTravelUnderneathIt() {
        // four blocks of travel over a second, with the middle half of it doubled
        NotifyEvent doubled = WarpFixtures.window(0, 0.25f, 0.5f, new ScaleModifier(1f, 1f, 2f));
        Clip clip = WarpFixtures.travel("c", 1f, 0f, 0f, 4f, doubled);
        Montage montage = WarpFixtures.montage(Clip.NO_NOTIFIES, clip);
        var clips = WarpFixtures.clipsOf(clip);
        List<WarpWindow> windows = MotionWarping.scan(montage, clips);
        assertEquals(1, windows.size());

        float[] out = new float[4];
        MotionWarping.travelScaled(montage, clips, 0f, 1f, windows, out, new Vector3f());
        // 1 before the window, 2 inside it doubled to 4, 1 after — six, not the eight a whole-range
        // scale would give and not the four an ignored window would
        assertEquals(6f, out[2], EPS, "only the piece inside the window is stretched");

        float[] outside = new float[4];
        MotionWarping.travelScaled(montage, clips, 0.75f, 1f, windows, outside, new Vector3f());
        assertEquals(1f, outside[2], EPS, "a range entirely past the window is untouched");

        float[] inside = new float[4];
        MotionWarping.travelScaled(montage, clips, 0.25f, 0.75f, windows, inside, new Vector3f());
        assertEquals(4f, inside[2], EPS, "and one entirely inside it is doubled");
    }

    @Test
    void theScanFindsWindowsOnTheMontageAndInsideItsClips() {
        // a clip with its own window, played at double speed from 0.5 s in, after a plain clip
        NotifyEvent clipWindow = WarpFixtures.window(7, 0.5f, 0.5f, new ScaleModifier(2f, 1f, 1f));
        Clip plain = WarpFixtures.travel("plain", 1f, 4f, 0f, 0f);
        Clip withWindow = WarpFixtures.travel("with", 2f, 4f, 0f, 0f, clipWindow);
        List<MontageSegment> segments = new ArrayList<>();
        segments.add(new MontageSegment("plain", 0f, 1f));
        segments.add(new MontageSegment("with", 1f, 0.5f, 2f, 2f, 1)); // clip 0.5..2 at 2×: 0.75 s of track
        Montage montage = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", segments)),
                Montage.defaultSections(),
                WarpFixtures.INSTANT,
                WarpFixtures.INSTANT,
                -1f,
                true,
                "",
                0,
                new NotifyEvent[] {
                    WarpFixtures.window(1, 0.2f, 0.3f, skew("a")),
                    NotifyEvent.instant(2, 0.4f, 0, new InstantNotify() {
                        @Override
                        public NotifyType<?> type() {
                            return WarpFixtures.WindowNotify.TYPE;
                        }

                        @Override
                        public CompoundTag save() {
                            return new CompoundTag();
                        }

                        @Override
                        public void load(CompoundTag tag) {}

                        @Override
                        public void notify(NotifyContext ctx) {}
                    })
                });
        List<WarpWindow> windows = MotionWarping.scan(montage, WarpFixtures.clipsOf(plain, withWindow));
        assertEquals(2, windows.size(), "the montage's window and the clip's; an instant is not a window");
        assertEquals(0, windows.get(0).index());
        assertEquals(0.2f, windows.get(0).start(), EPS);
        assertEquals(0.5f, windows.get(0).end(), EPS);
        assertEquals("m", windows.get(0).source());
        // the clip window at clip 0.5..1.0 is track 1.0..1.25: the segment starts at clip 0.5 and runs at 2×
        assertEquals(1, windows.get(1).index());
        assertEquals(1f, windows.get(1).start(), EPS);
        assertEquals(1.25f, windows.get(1).end(), EPS);
        assertEquals("with", windows.get(1).source());
        assertSame(ScaleModifier.class, windows.get(1).modifier().getClass());
    }

    @Test
    void aLoopingSegmentContributesItsWindowOncePerLapAndBackwardsPlayFlipsIt() {
        NotifyEvent clipWindow = WarpFixtures.window(7, 0.25f, 0.25f, new ScaleModifier(2f, 1f, 1f));
        Clip clip = WarpFixtures.travel("c", 1f, 4f, 0f, 0f, clipWindow);
        List<MontageSegment> segments = List.of(new MontageSegment("c", 0f, 0f, 1f, 1f, 2));
        Montage looping = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", segments)),
                Montage.defaultSections(),
                WarpFixtures.INSTANT,
                WarpFixtures.INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        List<WarpWindow> windows = MotionWarping.scan(looping, WarpFixtures.clipsOf(clip));
        assertEquals(2, windows.size());
        assertEquals(0.25f, windows.get(0).start(), EPS);
        assertEquals(1.25f, windows.get(1).start(), EPS);
        assertEquals(1.5f, windows.get(1).end(), EPS);

        Montage backwards = new Montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("c", 0f, 0f, 1f, -1f, 1)))),
                Montage.defaultSections(),
                WarpFixtures.INSTANT,
                WarpFixtures.INSTANT,
                -1f,
                true,
                "",
                0,
                Clip.NO_NOTIFIES);
        windows = MotionWarping.scan(backwards, WarpFixtures.clipsOf(clip));
        assertEquals(1, windows.size());
        assertEquals(0.5f, windows.get(0).start(), EPS, "clip 0.25..0.5 played backwards is track 0.5..0.75");
        assertEquals(0.75f, windows.get(0).end(), EPS);
    }

    @Test
    void aWindowActivatesWhenEnteredAndIsDroppedWhenLeft() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0.2f, 0.3f, skew("t"))}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.targets.addOrUpdate(WarpTarget.at("t", 8f, 0f, 0f));
        List<String> heard = new ArrayList<>();
        body.warping.setListener(new MotionWarping.Listener() {
            @Override
            public void onWarpBegin(WarpWindow window) {
                heard.add("begin " + window.index());
            }

            @Override
            public void onWarpUpdate(WarpWindow window) {
                heard.add("update");
            }

            @Override
            public void onWarpEnd(WarpWindow window) {
                heard.add("end " + window.index());
            }
        });
        body.run(0.15f, 0.05f);
        assertEquals(0, body.warping.activeCount(), "before the window");
        assertFalse(body.warping.isWarping());
        body.tick(0.05f); // 0.15 -> 0.20: from is still 0.15
        assertEquals(0, body.warping.activeCount());
        body.tick(0.05f); // from 0.20: inside
        assertEquals(1, body.warping.activeCount());
        assertTrue(body.warping.isWarping());
        assertNotNull(body.warping.stateOf(0));
        assertEquals(0.2f, body.warping.stateOf(0).actualStartTime, EPS);
        assertEquals(List.of("begin 0", "update"), heard);
        body.run(0.5f, 0.05f); // from reaches 0.50 = end: dropped
        assertEquals(1, body.warping.activeCount(), "from 0.45 was the last inside tick");
        body.tick(0.05f);
        assertEquals(0, body.warping.activeCount());
        assertEquals("end 0", heard.get(heard.size() - 1));
        assertNull(body.warping.stateOf(0));
    }

    @Test
    void aWindowWithNoTargetGoesQuietAndSaysSoOnce() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage =
                WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, skew("missing"))}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.yaw = 180f; // facing −z: the model's +x is the world's +x
        List<String> heard = new ArrayList<>();
        body.warping.setListener(new MotionWarping.Listener() {
            @Override
            public void onWarpBegin(WarpWindow window) {
                heard.add("begin");
            }

            @Override
            public void onWarpEnd(WarpWindow window) {
                heard.add("end");
            }
        });
        String said = "warp-no-target:" + montage.name() + ":missing";
        assertFalse(WarnOnce.said(said), "nothing said yet");
        body.tick(0.05f);
        assertEquals(RootMotionModifier.Phase.DISABLED, body.warping.stateOf(0).phase);
        assertTrue(
                WarnOnce.said(said), "and it said so — which is the whole of what a body with no target gets to see");
        assertEquals(List.of("begin", "end"), heard, "activated, then deactivated the same tick");
        assertFalse(body.warping.isWarping());
        body.targets.addOrUpdate(WarpTarget.at("missing", 8f, 0f, 0f));
        body.run(1f, 0.05f);
        assertEquals(4f, body.position.x, EPS, "the animation as authored; the late target changes nothing");
    }

    /** Unread, a following target is at the level's origin, which is not where the entity is. */
    @Test
    void aWindowOnAnEntityNotHereYetPlaysAsAuthoredUntilItIs() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage =
                WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, skew("unread"))}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.yaw = 180f;
        body.position.set(100d, 0d, 0d);
        WarpTarget following = WarpTarget.following("unread", 7, "", true, OffsetDirection.WORLD, null, 0f);
        // the target of that name before it held the body still
        body.targets.addOrUpdate(WarpTarget.at("unread", 8f, 0f, 0f).withPaused(false, true));
        body.run(0.1f, 0.05f);
        assertEquals(100f, body.position.x, EPS, "held");
        body.targets.addOrUpdate(following);
        body.run(0.5f, 0.05f);
        assertEquals(101.6f, body.position.x, EPS, "as authored, the entity unread");
        assertEquals(180f, Math.abs(body.yaw), EPS, "and turned nowhere");
        assertTrue(WarnOnce.said("warp-target-unread:" + montage.name() + ":unread"), "and it said so");
        body.targets.addOrUpdate(following.resolvedFrom(108d, 0d, 0d, 180f, 0d, 0d, 0d));
        body.run(1f, 0.05f);
        assertEquals(108f, body.position.x, EPS, "bent onto it from when it was");
    }

    /**
     * Unreal drops a modifier whose position was moved by hand while it was active
     * ({@code URootMotionModifier::Update}) and lets the next update start it over: a section jump back into a window
     * is a new pass, anchored where the jump landed, not a continuation of the old one from where the window first
     * opened.
     */
    @Test
    void aJumpOfThePlayheadStartsTheWindowOver() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, skew("t"))}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.yaw = 180f;
        body.targets.addOrUpdate(WarpTarget.at("t", 8f, 0f, 0f));
        List<String> heard = new ArrayList<>();
        body.warping.setListener(new MotionWarping.Listener() {
            @Override
            public void onWarpBegin(WarpWindow window) {
                heard.add("begin");
            }

            @Override
            public void onWarpEnd(WarpWindow window) {
                heard.add("end");
            }
        });
        body.run(0.5f, 0.05f);
        assertEquals(0f, body.warping.stateOf(0).actualStartTime, EPS);
        assertEquals(List.of("begin"), heard);
        // the montage was jumped back to 0.2: the same window, a new pass from there
        body.trackPosition = 0.2f;
        body.tick(0.05f);
        assertEquals(List.of("begin", "end", "begin"), heard, "the old pass ended, a new one began");
        assertEquals(0.2f, body.warping.stateOf(0).actualStartTime, EPS, "anchored where the jump landed");
        assertEquals(1, body.warping.activeCount());
        // and a jump forward past the window's end simply leaves it
        body.trackPosition = 1.5f;
        body.tick(0.05f);
        assertEquals(0, body.warping.activeCount());
        assertEquals("end", heard.get(heard.size() - 1));
    }

    @Test
    void overlappingWindowsBothRunAndTheLaterOneWins() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(
                new NotifyEvent[] {
                    WarpFixtures.window(1, 0f, 1f, skew("near")), WarpFixtures.window(2, 0f, 1f, skew("far"))
                },
                clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.yaw = 180f;
        body.targets.addOrUpdate(WarpTarget.at("near", 6f, 0f, 0f));
        body.targets.addOrUpdate(WarpTarget.at("far", 12f, 0f, 0f));
        body.run(1f, 0.05f);
        assertEquals(2, body.warping.windows().size());
        assertEquals(12f, body.position.x, EPS, "each re-extracts from the asset; the last one's answer stands");
    }

    @Test
    void theStateCrossesTheWireAndCopiesDeep() {
        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(
                new NotifyEvent[] {
                    WarpFixtures.window(
                            1,
                            0f,
                            1f,
                            SkewWarpModifier.builder()
                                    .warpTargetName("t")
                                    .staticWarpPoint(1f, 0f, 0f, 0f)
                                    .build())
                },
                clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.yaw = 180f;
        body.ctx.warpPoints = new WarpPointResolver() {
            @Override
            public boolean rootAt(float trackTime, float[] out) {
                out[0] = 4f;
                out[1] = out[2] = out[3] = 0f;
                return true;
            }

            @Override
            public boolean rootRelativeToBone(String bone, float trackTime, float[] out) {
                return false;
            }
        };
        body.targets.addOrUpdate(WarpTarget.at("t", 8f, 0f, 0f, 90f).withPaused(true, false));
        body.run(0.3f, 0.05f);
        RootMotionModifier.State state = body.warping.stateOf(0);
        assertTrue(state.hasCachedTarget);
        assertTrue(state.hasWarpPointOffset);
        assertEquals(3f, state.warpPointOffset.x, EPS, "the root is 3 units past the warp point at the end");

        ESStateBytes bytes = new ESStateBytes();
        body.warping.write(bytes);
        MotionWarping read = new MotionWarping();
        read.read(ESStateBytes.reading(bytes.toByteArray()));
        assertEquals(1, read.activeCount(), "read before binding: kept by window number");
        RootMotionModifier.State back = read.stateOf(0);
        assertEquals(state.phase, back.phase);
        assertEquals(state.actualStartTime, back.actualStartTime, 0f);
        assertEquals(state.start, back.start);
        assertEquals(state.startYaw, back.startYaw, 0f);
        assertEquals(state.cachedTarget, back.cachedTarget);
        assertEquals(state.cachedTargetYaw, back.cachedTargetYaw, 0f);
        assertEquals(state.warpPointOffset, back.warpPointOffset);
        assertEquals(state.warpPointOffsetYaw, back.warpPointOffsetYaw, 0f);
        assertTrue(back.warpingPaused);
        assertFalse(back.rootMotionPaused);
        assertTrue(back.warpPointResolved);
        assertFalse(back.derivedReady, "what comes from the asset is rebuilt, not sent");
        read.bind(montage, body.clips);
        assertEquals(1, read.activeCount());

        MotionWarping copy = new MotionWarping();
        copy.copyFrom(body.warping);
        copy.stateOf(0).actualStartTime = 99f;
        assertEquals(0f, body.warping.stateOf(0).actualStartTime, EPS, "a copy's state is its own");
        assertTrue(copy.toString().contains("skew warp"));

        // a state for a window the bound asset does not have is dropped on bind
        MotionWarping stray = new MotionWarping();
        ESStateBytes odd = new ESStateBytes();
        odd.f32(Float.NaN); // where the last tick ended: none yet
        odd.varInt(1);
        odd.varInt(5);
        state.write(odd);
        stray.read(ESStateBytes.reading(odd.toByteArray()));
        assertEquals(1, stray.activeCount());
        stray.bind(montage, body.clips);
        assertEquals(0, stray.activeCount());
    }

    @Test
    void unboundOrResetItDoesNothing() {
        MotionWarping warping = new MotionWarping();
        WarpContext ctx = new WarpContext();
        float[] delta = {1f, 2f, 3f, 0f};
        warping.process(ctx, delta);
        assertEquals(1f, delta[0]);
        assertFalse(warping.isBound());

        Clip clip = WarpFixtures.travel("lunge", 1f, 4f, 0f, 0f);
        Montage montage = WarpFixtures.montage(new NotifyEvent[] {WarpFixtures.window(1, 0f, 1f, skew("t"))}, clip);
        WarpFixtures.Body body = new WarpFixtures.Body(montage, clip);
        body.targets.addOrUpdate(WarpTarget.at("t", 8f, 0f, 0f));
        body.tick(0.05f);
        assertEquals(1, body.warping.activeCount());
        body.warping.reset();
        assertEquals(0, body.warping.activeCount());
        assertTrue(body.warping.isBound(), "reset forgets the activations, not the asset");
        body.warping.unbind();
        assertFalse(body.warping.isBound());
        assertTrue(body.warping.windows().isEmpty());
    }
}
