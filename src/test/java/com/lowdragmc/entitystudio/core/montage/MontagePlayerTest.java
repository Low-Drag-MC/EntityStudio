package com.lowdragmc.entitystudio.core.montage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@link MontagePlayer} and {@link MontageInstance} against the behaviour {@code FAnimMontageInstance}
 * has (doc 24 §4.9.2). Steps are eighths of a second so positions stay exact in float.
 */
class MontagePlayerTest {

    private static final float STEP = 0.125f;
    private static final float EPS = 1e-4f;
    private static final MontageBlend INSTANT = new MontageBlend(0f, AlphaBlendOption.LINEAR, "");
    private static final MontageBlend LINEAR_QUARTER = new MontageBlend(0.25f, AlphaBlendOption.LINEAR, "");

    // ---- fixtures ----

    static Clip clip(String name, float duration, NotifyEvent... notifies) {
        return new Clip(name, duration, false, new Track[0], notifies, null);
    }

    /** A 1 s clip whose root travels one block along +x, root motion enabled. */
    static Clip rootClip(String name, boolean enabled) {
        return rootClip(name, enabled, 1f, 0f);
    }

    /** A 1 s clip whose root travels {@code x} and {@code z}; {@code enabled} offers it as movement. */
    static Clip rootClip(String name, boolean enabled, float x, float z) {
        Track position =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                    0f, 0f, 0f, x, 0f, z
                });
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(position, 1f))
                .withRootMotionEnabled(enabled);
    }

    static final class Library implements ClipResolver {
        final Map<String, Clip> clips = new HashMap<>();

        Library with(Clip... added) {
            for (Clip clip : added) {
                clips.put(clip.name(), clip);
            }
            return this;
        }

        @Override
        public Clip resolve(String name) {
            return clips.get(name);
        }
    }

    static MontageSlotTrack slot(String slot, Clip... clips) {
        List<MontageSegment> segments = new ArrayList<>();
        float cursor = 0f;
        for (Clip clip : clips) {
            segments.add(new MontageSegment(clip.name(), cursor, clip.duration()));
            cursor += clip.duration();
        }
        return new MontageSlotTrack(slot, segments);
    }

    static Montage montage(
            String name,
            String group,
            List<MontageSlotTrack> slots,
            List<MontageSection> sections,
            MontageBlend blendIn,
            MontageBlend blendOut,
            float trigger,
            boolean autoBlendOut,
            NotifyEvent... notifies) {
        return new Montage(name, group, slots, sections, blendIn, blendOut, trigger, autoBlendOut, "", 0, notifies);
    }

    /** One clip on the default slot, instant blend in, a quarter-second linear blend out. */
    static Montage simple(Clip clip, List<MontageSection> sections, NotifyEvent... notifies) {
        return montage(
                clip.name() + "_m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                sections,
                INSTANT,
                LINEAR_QUARTER,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true,
                notifies);
    }

    static final class Recorder implements MontageListener {
        final List<String> events = new ArrayList<>();
        final List<NotifyFire> fires = new ArrayList<>();

        @Override
        public void onMontageStarted(MontageInstance instance) {
            events.add("started:" + instance.montage().name());
        }

        @Override
        public void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
            events.add("blendOut:" + instance.montage().name() + ":" + interrupted);
        }

        @Override
        public void onMontageBlendedIn(MontageInstance instance) {
            events.add("blendedIn:" + instance.montage().name());
        }

        @Override
        public void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
            events.add("ended:" + montage.name() + ":" + interrupted);
        }

        @Override
        public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
            events.add("section:" + section + ":" + looped);
        }

        String fire(int i) {
            NotifyFire fire = fires.get(i);
            return fire.phase() + ":" + fire.name() + (fire.phase() == NotifyPhase.END ? ":" + fire.reachedEnd() : "");
        }
    }

    static MontagePlayer player(Library library, Recorder recorder) {
        MontagePlayer player = new MontagePlayer(library);
        player.addListener(recorder);
        // the branching points go through a dispatcher, as they do on a component; the recorder listens
        var dispatcher = new NotifyDispatcher();
        dispatcher.setMontages(player);
        dispatcher.addListener(recorder.fires::add);
        player.setNotifySink(dispatcher);
        return player;
    }

    static void advance(MontagePlayer player, int steps) {
        for (int i = 0; i < steps; i++) {
            player.advance(STEP);
        }
    }

    // ---- tests ----

    @Test
    void playStartsAtOnceAndBlendsInOverTheMontagesBlendInTime() {
        Clip clip = clip("walk", 2f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""),
                LINEAR_QUARTER,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);

        int id = player.play(montage);
        assertTrue(id > 0);
        assertEquals(List.of("started:m"), recorder.events);
        MontageInstance instance = player.instance(id);
        assertNotNull(instance);
        assertEquals(0f, instance.weight(), 0f);
        assertTrue(instance.isActive());
        assertTrue(instance.isPlaying());

        player.advance(0.25f);
        assertEquals(0.5f, instance.weight(), EPS);
        assertEquals(0.25f, instance.position(), EPS);
        assertEquals(List.of("started:m"), recorder.events);

        player.advance(0.25f);
        assertEquals(1f, instance.weight(), 0f);
        assertEquals(List.of("started:m", "blendedIn:m"), recorder.events);
        assertEquals("Default", player.currentSection(montage));
        assertTrue(player.isPlaying(montage));
        assertTrue(player.isPlaying(null));

        // blending out: playing to nobody, as Unreal's Montage_IsPlaying counts only active instances, named or not;
        // still there to Is Any Montage Playing (Unreal's MontageInstances.Num() > 0)
        player.stop(0.5f, montage);
        player.advance(0.1f);
        assertTrue(instance.isPlaying(), "the instance itself still advances while it blends out");
        assertFalse(player.isPlaying(montage));
        assertFalse(player.isPlaying(null));
        assertTrue(player.hasInstanceOf(null));
    }

    private static Montage plain(String name, Clip clip) {
        return montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                LINEAR_QUARTER,
                LINEAR_QUARTER,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true);
    }

    /** One laid over the rest is found by its name alone; what stops or slows every play takes it along. */
    @Test
    void aPlaySetAsideIsNoAnswerToAnyMontage() {
        Clip clip = clip("walk", 2f);
        Montage over = plain("over", clip);
        Montage swing = plain("swing", clip);
        MontagePlayer player = new MontagePlayer(new Library().with(clip));
        int flinch = player.play(over, 1f, 0f, false);
        player.setAside(flinch);
        assertFalse(player.isPlaying(null));
        assertFalse(player.isActive(null));
        assertFalse(player.hasInstanceOf(null));
        assertEquals("", player.currentSection(null));
        assertTrue(player.isPlaying(over));

        player.play(swing, 1f, 0.5f, false);
        assertTrue(player.isPlaying(null));
        assertEquals(0.5f, player.position(null), EPS, "the swing's, not the first one's");
        player.stop(0f, null);
        assertFalse(player.isActive(over));
    }

    /**
     * A blend in and a blend out that follow a drawn curve — Unreal's {@code CustomCurve} on the montage's
     * {@code FAlphaBlendArgs}: Custom reads it, and the curve is carried by the blend the instance runs, on the way in
     * ({@code FAlphaBlend(const FAlphaBlendArgs&)}) and on the way out ({@code InitializeBlend}).
     */
    @Test
    void aCustomBlendInAndOutFollowTheirDrawnCurves() {
        Clip clip = clip("walk", 2f);
        // in: most of the way there a quarter of the way through; out: barely gone halfway through
        var in = new RichCurve();
        in.addKey(0f, 0f);
        in.addKey(0.25f, 0.8f);
        in.addKey(1f, 1f);
        var out = new RichCurve();
        out.addKey(0f, 0f);
        out.addKey(0.5f, 0.1f);
        out.addKey(1f, 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                new MontageBlend(1f, AlphaBlendOption.CUSTOM, in, ""),
                new MontageBlend(1f, AlphaBlendOption.CUSTOM, out, ""),
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                false);
        MontagePlayer player = player(new Library().with(clip), new Recorder());
        MontageInstance instance = player.instance(player.play(montage));

        player.advance(0.25f);
        assertEquals(0.8f, instance.weight(), EPS);
        player.advance(0.75f);
        assertEquals(1f, instance.weight(), 0f);

        player.stop(-1f, montage); // the montage's own blend out
        player.advance(0.5f);
        assertEquals(0.9f, instance.weight(), EPS); // from 1 toward 0, a tenth of the way along the drawn shape
    }

    /**
     * How a play's root motion mixes in is on its instance by the time anybody hears it started —
     * that is where the body's move is made — and a play that says nothing is Unreal's default.
     */
    @Test
    void aPlaysRootMotionMixIsOnItsInstanceWhenItStarts() {
        Clip clip = rootClip("lunge", true);
        Montage montage = simple(clip, Montage.defaultSections());
        List<RootMotionMix> heard = new ArrayList<>();
        MontagePlayer player = new MontagePlayer(new Library().with(clip));
        player.addListener(new MontageListener() {
            @Override
            public void onMontageStarted(MontageInstance instance) {
                heard.add(instance.rootMotionMix());
            }
        });
        var locked = new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.LOCKED);

        player.play(montage, "lib:lunge", 1f, 0f, true, 0, locked);
        player.play(montage, "lib:lunge", 1f, 0f, true, 0);

        assertEquals(List.of(locked, RootMotionMix.DEFAULT), heard);
    }

    @Test
    void aMontageWithNothingToPlayIsRefused() {
        Montage empty = montage(
                "e",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot")),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                true);
        MontagePlayer player = player(new Library(), new Recorder());
        assertEquals(-1, player.play(empty));
        assertTrue(player.instances().isEmpty());
    }

    @Test
    void theDefaultAutoBlendOutStartsABlendOutTimeBeforeTheEndAndEndsWithTheMontage() {
        Clip clip = clip("swing", 1f);
        Montage montage = simple(clip, Montage.defaultSections());
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        int id = player.play(montage);
        MontageInstance instance = player.instance(id);

        advance(player, 5); // 0.625: 0.375 to go, more than the blend out
        // an instant blend-in is complete on the first update, and says so — as UpdateWeight does
        assertEquals(List.of("started:swing_m", "blendedIn:swing_m"), recorder.events);
        assertFalse(instance.isStopped());

        advance(player, 1); // 0.75: exactly a blend-out time to go
        assertEquals(List.of("started:swing_m", "blendedIn:swing_m", "blendOut:swing_m:false"), recorder.events);
        assertTrue(instance.isStopped());
        assertFalse(instance.isInterrupted());
        assertEquals(0.25f, instance.blend().blendTime(), EPS); // the time left, so it ends with the montage
        assertEquals(1f, instance.weight(), 0f); // nothing gone yet

        advance(player, 1); // 0.875
        assertEquals(0.5f, instance.weight(), EPS);
        assertTrue(instance.isValid());

        advance(player, 1); // 1.0: ran off the end, blend complete
        assertEquals(
                List.of("started:swing_m", "blendedIn:swing_m", "blendOut:swing_m:false", "ended:swing_m:false"),
                recorder.events);
        assertFalse(instance.isValid());
        assertTrue(player.instances().isEmpty());
        assertFalse(player.isActive(montage));
    }

    @Test
    void aCustomTriggerTimeBlendsOverTheAuthoredTimeInstead() {
        Clip clip = clip("swing", 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                new MontageBlend(0.1f, AlphaBlendOption.LINEAR, ""),
                0.5f,
                true);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));

        advance(player, 3); // 0.375: 0.625 to go
        assertFalse(instance.isStopped());
        advance(player, 1); // 0.5: 0.5 to go → trigger
        assertTrue(instance.isStopped());
        assertEquals(0.1f, instance.blend().blendTime(), EPS);
        advance(player, 1); // blend of 0.1 finished inside this step
        assertEquals(List.of("started:m", "blendedIn:m", "blendOut:m:false", "ended:m:false"), recorder.events);
        assertFalse(instance.isValid());
    }

    @Test
    void anAuthorMaySwitchAutoBlendOutOffAndTheMontageThenParksAtItsEnd() {
        Clip clip = clip("hold", 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));
        advance(player, 12);
        assertFalse(instance.isPlaying());
        assertTrue(instance.isActive());
        assertEquals(1f, instance.weight(), 0f);
        assertEquals(1f - MontageInstance.KINDA_SMALL / 2f, instance.position(), 1e-6f);
        assertEquals(List.of("started:m", "blendedIn:m"), recorder.events);
    }

    @Test
    void sectionsChainAndLoopAcrossTheirBoundaries() {
        Clip clip = clip("cycle", 1f);
        Montage montage = simple(clip, List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f, "A")));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));

        player.advance(0.625f);
        assertEquals(0.625f, instance.position(), EPS);
        assertEquals(List.of("started:cycle_m", "blendedIn:cycle_m", "section:B:false"), recorder.events);
        assertEquals("B", instance.currentSection());

        player.advance(0.5f);
        assertEquals(0.125f, instance.position(), EPS);
        assertEquals("section:A:false", recorder.events.get(3));
        assertTrue(instance.isPlaying());
        assertFalse(instance.isStopped()); // a chained montage never auto blends out
    }

    /**
     * The road a replicated correction takes into a new section, which used to be silent — see
     * {@code MontagePlayer.setPositionOf} for what a frozen body under a lunging animation looked like, and
     * {@code MontageReplication} for who calls this.
     */
    @Test
    void aPositionSetIntoAnotherSectionIsAnnouncedLikeAnyOtherSectionChange() {
        Clip clip = clip("cycle", 1f);
        Montage montage = simple(
                clip,
                List.of(
                        new MontageSection("A", 0f), // unlinked: only a placement can leave A
                        new MontageSection("B", 0.4f),
                        new MontageSection("C", 0.7f)));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        int id = player.play(montage);
        MontageInstance instance = player.instance(id);
        player.advance(0.1f);
        assertEquals("A", instance.currentSection());
        int before = recorder.events.size();

        // the authority says section C; this copy is still in A
        assertTrue(player.setPositionOf(id, montage.sectionStart(2), false));
        player.advance(0f); // the queues are drained by the update
        assertEquals("C", instance.currentSection());
        assertEquals(List.of("section:C:false"), recorder.events.subList(before, recorder.events.size()));

        // and a correction WITHIN a section is not a section change — it must stay quiet, or every position nudge a
        // record carries would re-anchor whatever is listening
        int quiet = recorder.events.size();
        assertTrue(player.setPositionOf(id, montage.sectionStart(2) + 0.05f, false));
        player.advance(0f);
        assertEquals("C", instance.currentSection());
        assertEquals(List.of(), recorder.events.subList(quiet, recorder.events.size()));
    }

    /**
     * And Montage Set Position, the script's way of doing the same: a move into another section is announced, which is
     * what re-anchors a montage's root-motion travel. It used to set the position silently.
     */
    @Test
    void montageSetPositionIntoAnotherSectionIsAnnouncedToo() {
        Clip clip = clip("cycle", 1f);
        Montage montage = simple(
                clip,
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.4f), new MontageSection("C", 0.7f)));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));
        player.advance(0.1f);
        assertEquals("A", instance.currentSection());
        int before = recorder.events.size();

        assertTrue(player.setPosition(montage.sectionStart(1) + 0.05f, montage));
        player.advance(0f);
        assertEquals("B", instance.currentSection());
        assertEquals(List.of("section:B:false"), recorder.events.subList(before, recorder.events.size()));

        int quiet = recorder.events.size();
        assertTrue(player.setPosition(montage.sectionStart(1) + 0.1f, montage));
        player.advance(0f);
        assertEquals(List.of(), recorder.events.subList(quiet, recorder.events.size()), "within a section, quiet");
    }

    @Test
    void playedBackwardsTheSectionsChainByTheirPreviousLinksAndNotifiesAreCrossedTheOtherWay() {
        Clip clip = clip("cycle", 1f);
        // a three-cycle, so "previous" and "next" are different sections at every boundary
        Montage montage = simple(
                clip,
                List.of(
                        new MontageSection("A", 0f, "B"),
                        new MontageSection("B", 0.4f, "C"),
                        new MontageSection("C", 0.7f, "A")),
                TestNotifies.point(0.8f, "Hit"));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage, -1f, montage.length(), true));
        assertEquals(1f, instance.position(), EPS);
        assertEquals("C", instance.currentSection());
        // each boundary parks a hair inside the section it lands in, as UE's EndOffset does
        float slack = MontageInstance.KINDA_SMALL + EPS;

        player.advance(0.625f); // 1.0 -> C's start -> B -> B's start -> A -> 0.375
        assertEquals(0.375f, instance.position(), slack);
        assertEquals("A", instance.currentSection());
        assertEquals(
                List.of("started:cycle_m", "blendedIn:cycle_m", "section:B:false", "section:A:false"), recorder.events);
        assertEquals(1, player.notifyQueue().size());
        assertEquals("Hit", player.notifyQueue().refs().get(0).event().label()); // crossed on the way down
        assertTrue(instance.isPlaying());
        assertFalse(instance.isStopped()); // a chained montage never auto blends out

        player.advance(0.5f); // A's start -> C's end -> 0.875
        assertEquals(0.875f, instance.position(), slack);
        assertEquals("C", instance.currentSection());
        assertEquals("section:C:false", recorder.events.get(4));
    }

    @Test
    void playedBackwardsTheAutoBlendOutTriggersBeforeTheStartAndTheMontageEndsThere() {
        Clip clip = clip("swing", 1f);
        Montage montage = simple(clip, Montage.defaultSections());
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage, -1f, montage.length(), true));

        advance(player, 5); // 0.375: more than a blend-out time to the start
        assertEquals(0.375f, instance.position(), EPS);
        assertFalse(instance.isStopped());

        advance(player, 1); // 0.25: exactly a blend-out time to go
        assertTrue(instance.isStopped());
        assertFalse(instance.isInterrupted());
        assertEquals(0.25f, instance.blend().blendTime(), EPS);

        advance(player, 2); // 0: ran off the start, blend complete
        assertEquals(
                List.of("started:swing_m", "blendedIn:swing_m", "blendOut:swing_m:false", "ended:swing_m:false"),
                recorder.events);
        assertFalse(instance.isValid());
        assertTrue(player.instances().isEmpty());
    }

    @Test
    void playedBackwardsTheAutoBlendOutAsksThePreviousLinkNotTheNextOne() {
        // the gate that decides "there is nowhere further to go, start blending out" reads the link in the direction
        // of travel. Both other backwards tests are blind to it: the three-cycle has a link both ways everywhere, and a
        // default montage has one section and no links at all, so the two arrays are indistinguishable. Here they are
        // not: B is linked to A, and nothing is linked to B
        Clip clip = clip("combo", 1f);
        Montage montage = simple(
                clip,
                List.of(
                        new MontageSection("A", 0f), // no next: A is the end of the chain
                        new MontageSection("B", 0.5f, "A")));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage, -1f, montage.length(), true));
        assertEquals("B", instance.currentSection());

        advance(player, 2); // 0.75: a blend-out time from B's start
        assertTrue(instance.isStopped(), "nothing links back out of B, so this is the end of the road");
        advance(player, 4);
        assertFalse(instance.isValid());
        assertEquals(
                List.of("started:combo_m", "blendedIn:combo_m", "blendOut:combo_m:false", "ended:combo_m:false"),
                recorder.events,
                "and it never chained into A, which is only B's FORWARD neighbour");
    }

    @Test
    void aSectionLinkedToItselfReportsLooped() {
        Clip clip = clip("cycle", 1f);
        Montage montage = simple(clip, List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f, "B")));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));
        player.advance(1.125f);
        assertEquals(0.625f, instance.position(), EPS);
        assertEquals(
                List.of("started:cycle_m", "blendedIn:cycle_m", "section:B:false", "section:B:true"), recorder.events);
    }

    @Test
    void aLinkChangedByABranchingPointHandlerIsHonouredAtTheBoundaryItFiredBefore() {
        Clip clip = clip("combo", 1f);
        NotifyEvent branch = TestNotifies.point(0.2f, "Decide").withTickType(NotifyTickType.BRANCHING_POINT);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.4f), new MontageSection("C", 0.7f)),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                branch);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        // a listener reacting from inside the synchronous delivery — what a Montage Notify's script does
        var deciding = new NotifyDispatcher();
        deciding.setMontages(player);
        deciding.addListener(fire -> {
            recorder.fires.add(fire);
            if (fire.name().equals("Decide")) {
                player.setNextSection("A", "C", montage);
            }
        });
        player.setNotifySink(deciding);
        MontageInstance instance = player.instance(player.play(montage));

        player.advance(0.5f);
        assertEquals(1, recorder.fires.size());
        assertEquals(0.2f, recorder.fires.get(0).ref().atTime(), EPS); // fired exactly on its instant
        assertEquals(0.8f, instance.position(), EPS); // A's end → C's start → the rest
        assertEquals(List.of("started:m", "blendedIn:m", "section:C:false"), recorder.events);
    }

    /**
     * A branching point at the very start of a montage fires.
     *
     * <p>Unreal moves such a notify just after 0 ({@code CalculateOffsetForNotify}), and that is the only direction
     * that can work: a sub-stepper that begins at 0 and looks for markers in {@code (from, to]} can never report the
     * instant 0 itself. Not following Unreal here once left the first frame of a montage unable to carry a branching
     * point — a combo window opening on frame one, say.
     */
    @Test
    void aBranchingPointAtTheStartOfAMontageStillFires() {
        Clip clip = clip("swing", 1f);
        Montage montage = simple(
                clip,
                Montage.defaultSections(),
                TestNotifies.point(0f, "Open").withTickType(NotifyTickType.BRANCHING_POINT));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        player.play(montage);

        player.advance(0.1f);

        assertEquals(1, recorder.fires.size(), "fired once, on the first step");
        assertEquals("Open", recorder.fires.get(0).name());
    }

    /**
     * A montage started from inside the advance — the next swing a play's own branching point starts there, as a
     * combo's cancel point does — is weighed before its first step, as one played between frames is. Started after
     * this frame's weights were updated, it took that first step at weight 0, under every notify's weight threshold,
     * and what it crossed there never fired: an FX at its very start, the opening of a window that starts with it.
     */
    @Test
    void aMontageStartedFromInsideTheAdvanceFiresWhatSitsAtItsStart() {
        Clip charge = clip("charge", 1f);
        Clip drop = clip("drop", 1f);
        Montage first = simple(charge, Montage.defaultSections());
        Montage next = montage(
                "drop_m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", drop)),
                Montage.defaultSections(),
                LINEAR_QUARTER,
                LINEAR_QUARTER,
                -1f,
                false,
                TestNotifies.point(0f, "Burst"));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(charge, drop), recorder);
        player.play(first);
        int[] dropId = {-1};
        player.instances().get(0).stopAt(0.3f, () -> dropId[0] = player.play(next));

        advance(player, 3); // the stop point is crossed in the third

        assertTrue(dropId[0] >= 0, "the handler really did start it from inside the advance: " + recorder.events);
        assertEquals(
                List.of("Burst"),
                player.notifyQueue().refs().stream()
                        .filter(ref -> ref.montageInstanceId() == dropId[0])
                        .map(ref -> ref.event().label())
                        .toList(),
                "what sits at its start, queued on its first step");
        advance(player, 4);
        assertEquals(
                1,
                player.notifyQueue().refs().stream()
                        .filter(ref -> ref.montageInstanceId() == dropId[0])
                        .count(),
                "and only then");
    }

    /**
     * A window that closes exactly where its section ends still gets to decide what comes next — the combo window an
     * author reaches for first (doc 24 §4.16).
     *
     * <p>The window's End and the section's boundary are the same instant, and the boundary is consumed after the
     * events of the sub-step that reached it. Without Unreal's trigger offset ({@code CalculateOffsetFromSections}: a
     * marker on a boundary fires {@code 1e-4} before it) the End lands on the sub-step that has already read the link,
     * so the handler queues the next section one sub-step too late and the montage stops on the section it was in —
     * the author's last frame of the window silently does nothing.
     *
     * <p>Auto blend-out is off so that the only thing this can be measuring is the order of the two events: with it
     * on, the same montage would have begun blending out before the window even opened, which is a different (and
     * authored) deadline.
     *
     * <p>And the window has to open and close exactly once. The offset belongs to the notify, not to its marker: moving
     * only the marker closed the window on it and then found it open again on the boundary itself, so a script's window
     * handler ran twice — a combo that queued two stages from one press, a damage window that judged two hits.
     */
    @Test
    void aWindowClosingOnTheSectionBoundaryStillChoosesTheNextSection() {
        Clip clip = clip("combo", 1f);
        // the window runs 0.3 → 0.5, and section B starts at exactly 0.5
        NotifyEvent window = TestNotifies.state(0.3f, 0.2f, "ComboWindow").withTickType(NotifyTickType.BRANCHING_POINT);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.5f)),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                window);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        var deciding = new NotifyDispatcher();
        deciding.setMontages(player);
        deciding.addListener(fire -> {
            recorder.fires.add(fire);
            // the last thing the window does on its way out, which is when a combo script knows
            // whether the button was pressed
            if (fire.name().equals("ComboWindow") && fire.phase() == NotifyPhase.END) {
                player.setNextSection("A", "B", montage);
            }
        });
        player.setNotifySink(deciding);
        MontageInstance instance = player.instance(player.play(montage));

        player.advance(0.6f);

        assertEquals(List.of("started:m", "blendedIn:m", "section:B:false"), recorder.events);
        assertEquals(0.6f, instance.position(), EPS, "straight on into B rather than stopping at A's end");
        assertTrue(instance.isPlaying());
        List<String> windowPhases = new ArrayList<>();
        for (NotifyFire fire : recorder.fires) {
            if (fire.phase() != NotifyPhase.TICK) {
                windowPhases.add(fire.name() + ":" + fire.phase());
            }
        }
        assertEquals(
                List.of("ComboWindow:BEGIN", "ComboWindow:END"),
                windowPhases,
                "opened once and closed once — not reopened on the boundary its marker sat before");
    }

    @Test
    void stopBlendsOutAsInterruptedSilencesNotifiesAndOnlyEverShortens() {
        Clip clip = clip("swing", 1f);
        Montage montage = simple(clip, Montage.defaultSections(), TestNotifies.point(0.75f, "Late"));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));
        advance(player, 4); // 0.5

        player.stop(-1f, montage); // the montage's own 0.25
        assertTrue(instance.isStopped());
        assertTrue(instance.isInterrupted());
        assertEquals(0.25f, instance.blend().blendTime(), EPS);
        // a stopping montage is no longer "the active instance of" its asset, so a second stop
        // through the player finds nothing — Montage_Stop after ClearMontageInstanceReferences
        player.stop(0.01f, montage);
        assertEquals(0.25f, instance.blend().blendTime(), EPS);
        // the instance itself (a same-group play reaches it this way) only ever shortens
        instance.stop(1f, true);
        assertEquals(0.25f, instance.blend().blendTime(), EPS);
        instance.stop(0.125f, true);
        assertEquals(0.125f, instance.blend().blendTime(), EPS);

        advance(player, 1); // 0.625, weight → 0, complete → gone
        assertEquals(
                List.of("started:swing_m", "blendedIn:swing_m", "blendOut:swing_m:true", "ended:swing_m:true"),
                recorder.events);
        assertFalse(instance.isValid());
        assertTrue(player.notifyQueue().isEmpty());
    }

    @Test
    void anInterruptedInstanceQueuesNothingMore() {
        Clip clip = clip("swing", 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                new MontageBlend(1f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                TestNotifies.point(0.375f, "Muted"));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));
        advance(player, 2); // 0.25
        player.stop(-1f, montage); // a whole second of blend out: still playing through 0.375
        advance(player, 2); // 0.5
        assertTrue(instance.isPlaying());
        assertTrue(player.notifyQueue().isEmpty());
    }

    @Test
    void jumpingToASectionWhileBlendingOutBringsTheMontageBack() {
        Clip clip = clip("cycle", 1f);
        Montage montage = simple(clip, List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f, "A")));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));
        advance(player, 1);
        player.stop(-1f, montage);
        assertTrue(instance.isStopped());

        assertFalse(player.jumpToSection("B", montage)); // not the active instance any more
        assertTrue(instance.jumpToSection("B", false)); // but a held instance can be steered
        assertEquals(0.5f, instance.position(), 0f);
        assertFalse(instance.isStopped()); // OnMontagePositionChanged → Play again
        assertTrue(instance.isActive());
        player.advance(0f);
        assertEquals(
                List.of("started:cycle_m", "blendedIn:cycle_m", "blendOut:cycle_m:true", "section:B:false"),
                recorder.events);
        assertFalse(instance.jumpToSection("Nowhere", false));
        assertTrue(player.jumpToSection("A", montage)); // active again, so the player finds it
        assertEquals(0f, instance.position(), 0f);
    }

    @Test
    void branchingPointsFireOnTheirInstantAndAWindowTicksUntilItsEnd() {
        Clip clip = clip("attack", 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                TestNotifies.point(0.25f, "Swing").withTickType(NotifyTickType.BRANCHING_POINT),
                TestNotifies.state(0.5f, 0.25f, "Window").withTickType(NotifyTickType.BRANCHING_POINT));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        int id = player.play(montage);

        advance(player, 8);
        assertEquals(5, recorder.fires.size(), recorder.fires.toString());
        assertEquals("POINT:Swing", recorder.fire(0));
        assertEquals(0.25f, recorder.fires.get(0).ref().atTime(), EPS);
        assertEquals("BEGIN:Window", recorder.fire(1));
        assertEquals(0.5f, recorder.fires.get(1).ref().atTime(), EPS);
        assertEquals(0.25f, recorder.fires.get(1).totalDuration(), 0f);
        assertEquals("TICK:Window", recorder.fire(2));
        assertEquals(STEP, recorder.fires.get(2).frameDelta(), 0f);
        assertEquals("TICK:Window", recorder.fire(3));
        assertEquals("END:Window:true", recorder.fire(4));
        assertEquals(0.75f, recorder.fires.get(4).ref().atTime(), EPS);
        int windowId = recorder.fires.get(1).instanceId();
        assertEquals(windowId, recorder.fires.get(2).instanceId());
        assertEquals(windowId, recorder.fires.get(4).instanceId());
        for (NotifyFire fire : recorder.fires) {
            assertEquals(id, fire.ref().montageInstanceId());
        }
        assertTrue(player.notifyQueue().isEmpty()); // branching points never queue
    }

    /**
     * A window is open on {@code (time, endTime]}, so the playhead that stands on its start is not inside it yet, and
     * the one on its end still is — but the markers there have just opened and closed it. What is left of the tick after
     * a marker may be too little to move the playhead at all, and that step must not undo what the marker did: the next
     * tick would do it again, and the window would strike twice. At twenty ticks a second every window that starts or
     * ends on a twentieth was at risk, hence all of them here.
     */
    @Test
    void aWindowThePlayheadStandsOnAnEdgeOfIsBegunOnce() {
        Clip clip = clip("attack", 3f);
        for (int tick = 1; tick <= 50; tick++) {
            Recorder recorder = new Recorder();
            MontagePlayer player = player(new Library().with(clip), recorder);
            player.play(windowed(clip, tick * 0.05f, 0.1f));
            for (int i = 0; i < 59; i++) {
                player.advance(0.05f);
            }
            assertEquals(List.of(NotifyPhase.BEGIN, NotifyPhase.END), edges(recorder), "a window at tick " + tick);
        }
    }

    /** The same edges, and a hit-stop that holds the playhead there: what was opened stays open, and closed closed. */
    @Test
    void aWindowHeldOnItsEdgesByARateOfZeroIsBegunOnce() {
        Clip clip = clip("attack", 3f);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        player.play(windowed(clip, 0.5f, 0.25f));
        advance(player, 4); // 0.5: on the start
        assertEquals(List.of(NotifyPhase.BEGIN), edges(recorder));
        player.setPlayRate(0f, null);
        advance(player, 3);
        assertEquals(List.of(NotifyPhase.BEGIN), edges(recorder));
        player.setPlayRate(1f, null);
        advance(player, 2); // 0.75: on the end
        assertEquals(List.of(NotifyPhase.BEGIN, NotifyPhase.END), edges(recorder));
        player.setPlayRate(0f, null);
        advance(player, 3);
        player.setPlayRate(1f, null);
        advance(player, 2);
        assertEquals(List.of(NotifyPhase.BEGIN, NotifyPhase.END), edges(recorder));
    }

    private static Montage windowed(Clip clip, float start, float duration) {
        return montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                TestNotifies.state(start, duration, "Window").withTickType(NotifyTickType.BRANCHING_POINT));
    }

    private static List<NotifyPhase> edges(Recorder recorder) {
        return recorder.fires.stream()
                .map(NotifyFire::phase)
                .filter(phase -> phase != NotifyPhase.TICK)
                .toList();
    }

    /**
     * A branching-point window is the montage's to close, not the queue's. On a component the same dispatcher also
     * drains the graph's queue every frame, and that queue never mentions a window the montage opened synchronously —
     * step 2 of {@code dispatch} has to skip it, or every damage window closes on the first frame after it opens. No
     * other notify test catches a dispatcher that ends every untouched window.
     */
    @Test
    void aBranchingWindowSurvivesAQueueDispatchThatNeverMentionedIt() {
        Clip clip = clip("attack", 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                TestNotifies.state(0.5f, 0.25f, "Window").withTickType(NotifyTickType.BRANCHING_POINT));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        var dispatcher = (NotifyDispatcher) player.notifySink();
        player.play(montage);
        advance(player, 5); // 0.625: inside the window
        assertEquals("BEGIN:Window", recorder.fire(0));
        assertEquals(1, dispatcher.activeCount());

        // the frame's join: the graph's queue, which has nothing to say about this window
        dispatcher.dispatch(new NotifyQueue(), STEP);
        assertEquals(1, dispatcher.activeCount(), "the montage's window is not the queue's to close");
        assertTrue(recorder.fires.stream().noneMatch(f -> f.phase() == NotifyPhase.END), recorder.fires.toString());

        advance(player, 2); // 0.875: past the end
        assertEquals("END:Window:true", recorder.fire(recorder.fires.size() - 1));
        assertEquals(0, dispatcher.activeCount());
    }

    @Test
    void terminatingInsideAWindowEndsItAsNotReached() {
        Clip clip = clip("attack", 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                TestNotifies.state(0.5f, 0.4f, "Window").withTickType(NotifyTickType.BRANCHING_POINT));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        player.play(montage);
        advance(player, 5); // 0.625: inside the window
        assertEquals("BEGIN:Window", recorder.fire(0));

        player.terminateAll();
        assertEquals("END:Window:false", recorder.fire(recorder.fires.size() - 1));
        assertEquals("ended:m:false", recorder.events.get(recorder.events.size() - 1));
        assertTrue(player.instances().isEmpty());
    }

    /**
     * {@code onMontageEnded} is delivered synchronously from inside {@code terminateAll}, and a listener is allowed to
     * start the next montage from it — a script's On Blend Out is exactly that. The unconditional
     * {@code instances.clear()} that used to follow the flush threw that instance away without terminating it: it
     * never reported ended, and a branching-point window it had opened would have stayed open on a player nothing will
     * ever advance again.
     */
    @Test
    void aMontageAListenerStartsWhileEverythingIsEndingIsEndedToo() {
        Clip attack = clip("attack", 1f);
        Clip recover = clip("recover", 1f);
        Montage montage = simple(attack, Montage.defaultSections());
        // another group, so the follow-up's own play cannot be what stops anything
        Montage follow = montage(
                "recover_m",
                "Face",
                List.of(slot("Face", recover)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(attack, recover), recorder);
        player.addListener(new MontageListener() {
            @Override
            public void onMontageEnded(Montage ended, String assetRef, int instanceId, boolean interrupted) {
                if (ended == montage) {
                    player.play(follow);
                }
            }
        });
        player.play(montage);
        advance(player, 2);

        player.terminateAll();
        assertTrue(
                recorder.events.contains("started:recover_m"),
                "the listener really did start one from inside the flush: " + recorder.events);
        assertTrue(
                recorder.events.contains("ended:recover_m:false"),
                "and it was ended too, rather than dropped: " + recorder.events);
        assertTrue(player.instances().isEmpty(), "and nothing was left behind");
    }

    @Test
    void queuedNotifiesCarryTheInstanceIdAndBranchingPointsStayOutOfTheQueue() {
        Clip clip = clip("attack", 1f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                TestNotifies.point(0.3f, "Foot"),
                TestNotifies.point(0.4f, "Branch").withTickType(NotifyTickType.BRANCHING_POINT),
                TestNotifies.state(0.45f, 0.2f, "Held"));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        int id = player.play(montage);
        player.advance(0.5f);
        assertEquals(2, player.notifyQueue().size());
        assertEquals("Foot", player.notifyQueue().refs().get(0).event().label());
        assertEquals(id, player.notifyQueue().refs().get(0).montageInstanceId());
        assertSame(montage, player.notifyQueue().refs().get(0).source());
        assertEquals("Held", player.notifyQueue().refs().get(1).event().label());
        assertFalse(player.notifyQueue().refs().get(1).reachedEnd());
        assertEquals(1, recorder.fires.size());
        assertEquals("POINT:Branch", recorder.fire(0));
    }

    @Test
    void notifiesInsideASegmentsClipQueueInTheClipsOwnTimeAndOnlyWhenTheSlotIsRelevant() {
        Clip first = clip("first", 1f);
        Clip second = clip("second", 1f, TestNotifies.point(0.1f, "ClipFoot"));
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", first, second)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        Library library = new Library().with(first, second);

        MontagePlayer player = player(library, new Recorder());
        player.play(montage);
        player.advance(1.0f);
        assertTrue(player.notifyQueue().isEmpty()); // the second segment has not been entered
        player.advance(STEP); // 1.125 → 0.125 into the second clip
        assertEquals(1, player.notifyQueue().size());
        assertEquals("ClipFoot", player.notifyQueue().refs().get(0).event().label());
        assertSame(second, player.notifyQueue().refs().get(0).source());
        assertEquals(0.125f, player.notifyQueue().refs().get(0).atTime(), EPS);

        MontagePlayer muted = player(library, new Recorder());
        muted.play(montage);
        muted.advance(1f);
        muted.snapshotForEvaluation();
        muted.noteSlotRelevance("DefaultSlot", false);
        muted.advance(0.125f);
        assertTrue(muted.notifyQueue().isEmpty());
        muted.noteSlotRelevance("DefaultSlot", true);
        assertTrue(muted.isSlotRelevant("DefaultSlot"));
        assertFalse(muted.isSlotRelevant("Other"));
    }

    /**
     * On an idle body the last report about a slot is that it is empty, made before the play was there to be seen. The
     * play's first step fires its clips' notifies all the same; one in a slot no node reads fires none.
     */
    @Test
    void aPlaysFirstStepFiresItsClipsNotifiesOnAnIdleBody() {
        Clip swing = clip("swing", 1f, TestNotifies.point(0f, "Whoosh"), TestNotifies.point(0.3f, "Late"));
        Montage montage = simple(swing, Montage.defaultSections());
        MontagePlayer player = player(new Library().with(swing), new Recorder());
        player.snapshotForEvaluation();
        player.noteSlotRelevance("DefaultSlot", false);
        player.play(montage);
        player.advance(0.05f);
        assertEquals(1, player.notifyQueue().size());
        player.notifyQueue().reset();
        player.snapshotForEvaluation();
        player.noteSlotRelevance("DefaultSlot", false); // seen now, and out of sight
        player.advance(0.4f);
        assertTrue(player.notifyQueue().isEmpty());

        MontagePlayer unread = player(new Library().with(swing), new Recorder());
        unread.noteSlotRelevance("Other", true);
        unread.play(montage);
        unread.advance(0.05f);
        assertTrue(unread.notifyQueue().isEmpty());
    }

    /**
     * Relevance is what the last frame's graph update said, and only that. Unreal clears its slot weights every frame;
     * keeping ours meant a slot whose node stopped being updated — a state machine branch went inactive — went on
     * queueing its segments' notifies for ever.
     */
    @Test
    void slotRelevanceLastsOneFrameAndAnUnreportedSlotIsRelevant() {
        Clip first = clip("first", 1f);
        Clip second = clip("second", 1f, TestNotifies.point(0.1f, "Early"), TestNotifies.point(0.5f, "Late"));
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", first, second)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        MontagePlayer player = player(new Library().with(first, second), new Recorder());

        assertTrue(player.isSlotRelevant("DefaultSlot")); // nobody has reported: relevant
        player.play(montage);
        player.advance(1f);
        player.snapshotForEvaluation();
        player.noteSlotRelevance("DefaultSlot", false);
        assertFalse(player.isSlotRelevant("DefaultSlot"));
        player.advance(0.125f); // crosses Early, and drops it
        assertTrue(player.notifyQueue().isEmpty());
        assertTrue(player.isSlotRelevant("DefaultSlot"), "the report is one frame old and is gone");

        // the next frame nobody reports (the node is not being updated) — which is relevant again
        player.advance(0.5f); // crosses Late
        assertEquals(1, player.notifyQueue().size());
        assertEquals("Late", player.notifyQueue().refs().get(0).event().label());
    }

    /**
     * An instance holds the {@code Montage} it was played from, and saving in the editor hands out a new object for
     * the same asset. Matching by identity alone made Is Playing / Stop / Get Position quietly stop finding a montage
     * the character was visibly playing.
     */
    @Test
    void aResavedAssetIsStillTheMontageThatIsPlaying() {
        Clip clip = clip("swing", 1f);
        Montage montage = simple(clip, Montage.defaultSections());
        Montage resaved = simple(clip, Montage.defaultSections()); // same name, a new object
        assertNotSame(montage, resaved);
        MontagePlayer player = player(new Library().with(clip), new Recorder());
        player.play(montage);
        advance(player, 2);
        assertTrue(player.isPlaying(resaved));
        assertEquals(0.25f, player.position(resaved), EPS);
        assertNotNull(player.activeInstance(resaved));
        player.stop(-1f, resaved);
        assertTrue(player.instance(1).isStopped());
    }

    /**
     * The flag, not the travel: Unreal's {@code UAnimSequence::HasRootMotion} is {@code bEnableRootMotion}. A clip
     * whose root never moves — the importer gives it no track — but which offers root motion makes a root-motion
     * montage all the same, with nothing to give: the body is held where it stands, which is how a stance is played.
     */
    @Test
    void anInPlaceClipThatOffersRootMotionMakesARootMotionMontageThatTravelsNowhere() {
        Clip stance = new Clip("stance", 1f, false, new Track[0], Clip.NO_NOTIFIES, null).withRootMotionEnabled(true);
        Library library = new Library().with(stance);
        float[] delta = new float[4];

        MontagePlayer player = player(library, new Recorder());
        MontageInstance instance = player.instance(player.play(simple(stance, Montage.defaultSections())));
        assertTrue(instance.hasRootMotion());
        advance(player, 2);
        // what holds the body is the mover's move over this montage (MontageRootMotionMoveTest); what
        // accumulates here for the delta readers is nothing at all
        assertFalse(player.consumeRootMotion(delta));
        assertEquals(0f, delta[0], EPS);
        assertEquals(0f, delta[2], EPS);

        Clip declined = new Clip("declined", 1f, false, new Track[0], Clip.NO_NOTIFIES, null);
        MontagePlayer off = player(new Library().with(declined), new Recorder());
        assertFalse(off.instance(off.play(simple(declined, Montage.defaultSections())))
                .hasRootMotion());
    }

    /**
     * A branching window survives its montage changing clocks — out to the tick's dispatcher and back, as a client's
     * does when a hitch or F5 leaves the body undrawn: begun once, ended once. Through {@code adoptMontageWindows},
     * which is what the component calls, so the window and the player's sink cannot be moved apart. Moving only the
     * window began it a second time where the player still sent its branching points, and never ended the one that
     * moved.
     */
    @Test
    void aBranchingWindowTakenToTheOtherClockAndBackIsBegunOnceAndEndedOnce() {
        Clip clip = clip("swing", 2f);
        NotifyEvent window = TestNotifies.state(0.25f, 1.0f, "Window").withTickType(NotifyTickType.BRANCHING_POINT);
        MontagePlayer player = new MontagePlayer(new Library().with(clip));
        var frame = new NotifyDispatcher();
        var tick = new NotifyDispatcher();
        List<String> seen = new ArrayList<>();
        frame.setMontages(player);
        tick.setMontages(player);
        frame.addListener(fire -> seen.add("frame " + fire.phase()));
        tick.addListener(fire -> seen.add("tick " + fire.phase()));
        player.setNotifySink(frame);
        player.play(simple(clip, Montage.defaultSections(), window));

        advance(player, 3); // 0.375: inside the window
        tick.adoptMontageWindows(frame, player); // the body stopped being drawn
        advance(player, 3); // 0.75
        frame.adoptMontageWindows(tick, player); // and is drawn again
        advance(player, 6); // 1.5: past its end

        assertEquals(1, seen.stream().filter(s -> s.endsWith("BEGIN")).count(), "begun once: " + seen);
        assertEquals(
                List.of("frame END"),
                seen.stream().filter(s -> s.endsWith("END")).toList(),
                "ended once, where it was when it ended: " + seen);
        assertEquals(0, frame.activeCount() + tick.activeCount());
    }

    @Test
    void rootMotionTravelComesFromTheFirstSlotOnlyAndOnlyFromClipsThatEnableIt() {
        Clip moving = rootClip("moving", true);
        Clip still = rootClip("still", false);
        Library library = new Library().with(moving, still);
        float[] delta = new float[4];

        MontagePlayer player = player(library, new Recorder());
        MontageInstance instance = player.instance(player.play(simple(moving, Montage.defaultSections())));
        assertTrue(instance.hasRootMotion());
        advance(player, 2);
        assertTrue(player.consumeRootMotion(delta));
        assertEquals(0.25f, delta[0], EPS);
        assertEquals(0f, delta[2], EPS);
        assertFalse(player.consumeRootMotion(delta)); // consumed

        MontagePlayer off = player(library, new Recorder());
        assertFalse(
                off.instance(off.play(simple(still, Montage.defaultSections()))).hasRootMotion());
        advance(off, 2);
        assertFalse(off.consumeRootMotion(delta));

        // a root-motion clip on a later track makes a root-motion montage — Unreal's UAnimMontage::HasRootMotion asks
        // every slot track — but its travel is read from the first alone (ExtractRootMotionFromTrackRange), so this one
        // holds the body and moves it nowhere
        Montage secondSlotOnly = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", still), slot("UpperBody", moving)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        MontagePlayer other = player(library, new Recorder());
        assertTrue(other.instance(other.play(secondSlotOnly)).hasRootMotion());
        advance(other, 2);
        assertFalse(other.consumeRootMotion(delta));
        assertEquals(0f, delta[0], EPS);
    }

    /**
     * The rule the player keeps a root-motion instance for at all: two of them would both move the owner, so a second
     * one stops the first ({@code MontagePlayer.play}).
     *
     * <p>On different groups, deliberately. In the same group the play's own {@code stopAllInGroup} stops the first
     * anyway, so the test would pass with the root-motion rule deleted outright.
     */
    @Test
    void aSecondRootMotionMontageStopsTheFirstEvenInAnotherGroup() {
        Clip moving = rootClip("moving", true);
        Clip later = rootClip("later", true);
        MontagePlayer player = player(new Library().with(moving, later), new Recorder());
        MontageInstance first = player.instance(player.play(simple(moving, Montage.defaultSections())));
        assertTrue(first.hasRootMotion());
        assertFalse(first.isStopped());

        Montage otherGroup = montage(
                "m2",
                "Face",
                List.of(slot("Face", later)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        MontageInstance second = player.instance(player.play(otherGroup));
        assertTrue(second.hasRootMotion());
        assertTrue(first.isStopped(), "one root-motion montage at a time: the first was stopped");
        assertTrue(second.isActive(), "and the new one is the one that moves the owner");
    }

    /**
     * The per-segment gate, on a montage that does have root motion.
     *
     * <p>{@code rootMotionTravelComesFromTheFirstSlotOnlyAndOnlyFromClipsThatEnableIt} only proves the instance-level
     * one: a montage whose every clip declines never reaches the extraction at all, so deleting the per-segment check
     * leaves it green. Here the first clip offers its travel and the second does not — the only shape in which the
     * inner gate is the thing deciding.
     */
    @Test
    void aSegmentWhoseClipDeclinesContributesNothingEvenOnAMontageThatMoves() {
        Clip moving = rootClip("moving", true, 1f, 0f);
        Clip ghost = rootClip("ghost", false, 0f, 4f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", moving, ghost)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        MontagePlayer player = player(new Library().with(moving, ghost), new Recorder());
        MontageInstance instance = player.instance(player.play(montage));
        assertTrue(instance.hasRootMotion());

        float[] delta = new float[4];
        advance(player, 8); // the whole of the first clip
        assertTrue(player.consumeRootMotion(delta));
        assertEquals(1f, delta[0], EPS);
        assertEquals(0f, delta[2], EPS);

        advance(player, 4); // half of the second, which declines
        assertEquals(1.5f, instance.position(), EPS);
        assertFalse(player.consumeRootMotion(delta), "the declining clip contributed " + delta[2] + " along z");
        assertEquals(0f, delta[2], EPS);
    }

    @Test
    void playingInTheSameGroupStopsTheOldOneAsInterruptedWhileAnotherGroupCoexists() {
        Clip a = clip("a", 1f);
        Clip b = clip("b", 1f);
        Clip c = clip("c", 1f);
        Montage m1 = montage(
                "m1",
                "Combat",
                List.of(slot("DefaultSlot", a)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        Montage m2 = montage(
                "m2",
                "Combat",
                List.of(slot("DefaultSlot", b)),
                Montage.defaultSections(),
                LINEAR_QUARTER,
                LINEAR_QUARTER,
                -1f,
                false); // its blend-in is the old one's blend-out
        Montage m3 = montage(
                "m3", "Face", List.of(slot("Face", c)), Montage.defaultSections(), INSTANT, LINEAR_QUARTER, -1f, false);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(a, b, c), recorder);

        MontageInstance first = player.instance(player.play(m1));
        player.play(m3);
        advance(player, 1);
        MontageInstance second = player.instance(player.play(m2));
        assertTrue(first.isStopped());
        assertTrue(first.isInterrupted());
        assertTrue(player.isActive(m3));
        assertSame(second, player.activeInstance(m2));
        assertNull(player.activeInstance(m1));

        assertEquals(0.25f, first.blend().blendTime(), EPS);
        player.snapshotForEvaluation();
        assertEquals(2, player.evalCount()); // the stopping one still has weight; the new one none yet
        advance(player, 1);
        assertTrue(recorder.events.contains("blendOut:m1:true"));
        assertEquals(0.5f, first.weight(), EPS);
        assertEquals(0.5f, second.weight(), EPS);
        player.snapshotForEvaluation();
        assertEquals(3, player.evalCount());
        advance(player, 2);
        assertFalse(first.isValid());
        player.snapshotForEvaluation();
        assertEquals(2, player.evalCount());
    }

    @Test
    void theSnapshotSkipsInstancesWithoutWeight() {
        Clip clip = clip("walk", 2f);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                new MontageBlend(0.5f, AlphaBlendOption.LINEAR, ""),
                LINEAR_QUARTER,
                -1f,
                true);
        MontagePlayer player = player(new Library().with(clip), new Recorder());
        int id = player.play(montage);
        player.snapshotForEvaluation();
        assertEquals(0, player.evalCount());
        advance(player, 1);
        player.snapshotForEvaluation();
        assertEquals(1, player.evalCount());
        MontageEvalState state = player.evalState(0);
        assertEquals(id, state.instanceId());
        assertSame(montage, state.montage());
        assertEquals(0.125f, state.position(), EPS);
        assertEquals(0.25f, state.weight(), EPS);
    }

    @Test
    void subStepsAreCappedPerAdvanceAndTheRestOfTheTimeIsBanked() {
        Clip clip = clip("long", 2f);
        List<MontageSection> sections = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            sections.add(new MontageSection("S" + i, i * 0.1f, i < 19 ? "S" + (i + 1) : MontageSection.NONE));
        }
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                sections,
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage));

        player.advance(2f);
        assertEquals(0.9f, instance.position(), EPS); // nine sub-steps, one section each
        assertEquals(
                9,
                recorder.events.stream().filter(e -> e.startsWith("section:")).count());
        assertEquals(1.1f, instance.timeRemaining(), EPS);

        player.advance(0f);
        assertEquals(1.8f, instance.position(), EPS);
        player.advance(STEP);
        assertFalse(instance.isPlaying()); // ran off the end of S19
        assertEquals(2f, instance.position(), 1e-3f);
    }

    /** The report itself is a log line now (see {@code MontagePlayer.clipMissing}); this is the behaviour. */
    @Test
    void aSegmentWhoseClipIsMissingPlaysNothingAndStillTakesItsTime() {
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack("DefaultSlot", List.of(new MontageSegment("ghost", 0f, 1f)))),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        MontagePlayer player = player(new Library(), new Recorder());
        MontageInstance instance = player.instance(player.play(montage));
        assertNull(instance.clip(0, 0));
        advance(player, 2);
        assertEquals(0.25f, instance.position(), EPS); // time still passes
    }

    // ---- play rates other than ±1 --------------------------------------------------------------

    /** A four-second montage on one slot, one section, nothing that blends out on its own. */
    private static Montage plain(Clip clip) {
        return montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
    }

    /**
     * The rate scales three separate things in the sub-stepper — how far one step moves
     * ({@code deltaMove = timeRemaining × subPlayRate}), what that distance costs in wall clock
     * ({@code timeStep = deltaMove / subPlayRate}), and therefore what is banked. The tests above play at ±1, where
     * all three are the identity: dropping {@code |playRate|} and moving by the sign alone leaves them green.
     */
    @Test
    void thePlayheadMovesAtThePlayRateRatherThanAtOneMontageSecondPerSecond() {
        Clip clip = clip("long", 4f);
        Montage montage = plain(clip);

        MontagePlayer fast = player(new Library().with(clip), new Recorder());
        MontageInstance doubled = fast.instance(fast.play(montage, 2f, 0f, true));
        advance(fast, 1); // 0.125 s of wall clock
        assertEquals(0.25f, doubled.position(), EPS);
        advance(fast, 3); // 0.5 s of wall clock in all
        assertEquals(1f, doubled.position(), EPS);
        assertEquals(
                0f,
                doubled.timeRemaining(),
                EPS,
                "and the step was charged what it cost at the rate, so nothing is left banked");

        MontagePlayer slow = player(new Library().with(clip), new Recorder());
        MontageInstance halved = slow.instance(slow.play(montage, 0.5f, 0f, true));
        advance(slow, 4); // the same 0.5 s
        assertEquals(0.25f, halved.position(), EPS);
        assertEquals(0f, halved.timeRemaining(), EPS);
    }

    /**
     * Which wall-clock frame a boundary lands on is what an author hears: at double speed the chain into the next
     * section happens after half as much real time, not after the same amount.
     */
    @Test
    void aSectionBoundaryIsCrossedAtTheWallClockInstantTheRatePutsItAt() {
        Clip clip = clip("cycle", 1f);
        Montage montage = simple(clip, List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f, "A")));
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage, 2f, 0f, true));

        advance(player, 1); // 0.125 s → 0.25 in: not there yet
        assertEquals(0.25f, instance.position(), EPS);
        assertEquals(List.of("started:cycle_m", "blendedIn:cycle_m"), recorder.events);

        advance(player, 1); // 0.25 s → B's start, exactly
        assertEquals(0.5f, instance.position(), EPS);
        assertEquals("section:B:false", recorder.events.get(2));
        assertEquals("B", instance.currentSection());
    }

    /**
     * {@code GetRemainingPlayTimeToSectionEnd} divides by the rate, so the trigger is "a blend-out of wall clock left",
     * not "a blend-out of montage left". At double speed a montage with half of itself to go is already out of time.
     */
    @Test
    void theAutoBlendOutTriggerCountsPlaySecondsNotMontageSeconds() {
        Clip clip = clip("swing", 1f);
        Montage montage = simple(clip, Montage.defaultSections()); // 0.25 s blend out, default trigger
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);
        MontageInstance instance = player.instance(player.play(montage, 2f, 0f, true));

        advance(player, 1); // 0.25 in: 0.375 s of play left
        assertFalse(instance.isStopped());

        advance(player, 1); // 0.5 in: exactly a blend-out of play left
        assertTrue(instance.isStopped(), "half the montage is still to come, but only 0.25 s of it");
        assertEquals(0.25f, instance.blend().blendTime(), EPS);

        advance(player, 2); // 0.5 s: the montage ran out and the blend with it
        assertEquals(
                List.of("started:swing_m", "blendedIn:swing_m", "blendOut:swing_m:false", "ended:swing_m:false"),
                recorder.events);
        assertFalse(instance.isValid());
    }

    /** A rate set on a playing instance is the rate the very next frame steps at. */
    @Test
    void changingThePlayRateMidPlayTakesEffectOnTheNextFrame() {
        Clip clip = clip("long", 4f);
        Montage montage = plain(clip);
        MontagePlayer player = player(new Library().with(clip), new Recorder());
        MontageInstance instance = player.instance(player.play(montage));
        advance(player, 1);
        assertEquals(0.125f, instance.position(), EPS);

        assertTrue(player.setPlayRate(2f, montage));
        assertEquals(2f, instance.playRate(), 0f);
        advance(player, 1);
        assertEquals(0.375f, instance.position(), EPS, "the same frame now covers twice as much montage");

        assertTrue(player.setPlayRate(-1f, montage));
        advance(player, 1);
        assertEquals(0.25f, instance.position(), EPS, "and backwards from wherever it had got to");
    }

    /**
     * No montage named = every active one, which is Unreal's answer for a rate ({@code Montage_SetPlayRate}: "If no
     * Montage reference, do it on all active ones").
     *
     * <p>Deliberately different from its neighbours: {@code setPosition(null)} and {@code position(null)} act on one
     * instance, because a place in one montage means nothing in another. "Two montages in slow motion" makes sense;
     * "two montages at the same second" does not. Asserted with two groups playing at once — with one, the loop would
     * be indistinguishable from "whichever active one is found first".
     */
    @Test
    void aRateWithNoMontageNamedReachesEveryPlayingOne() {
        Clip first = clip("one", 4f);
        Clip second = clip("two", 4f);
        Montage upper = montage(
                "upper",
                "UpperBody",
                List.of(slot("UpperBody", second)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false);
        MontagePlayer player = player(new Library().with(first, second), new Recorder());
        MontageInstance one = player.instance(player.play(plain(first)));
        MontageInstance two = player.instance(player.play(upper));
        assertNotNull(two, "the second group plays alongside the first");

        assertTrue(player.setPlayRate(0.5f, null));
        assertEquals(0.5f, one.playRate(), 0f);
        assertEquals(0.5f, two.playRate(), 0f, "the second one too, not just the first found");
    }

    /** {@code Montage_GetPlayRate}: what it is playing at, and 0 when it is not playing. */
    @Test
    void theRateCanBeReadBackAndNothingPlayingReadsZero() {
        Clip clip = clip("long", 4f);
        Montage montage = plain(clip);
        MontagePlayer player = player(new Library().with(clip), new Recorder());
        assertEquals(0f, player.playRate(montage), 0f, "nothing is playing yet");

        player.play(montage, 0.25f, 0f, true);
        assertEquals(0.25f, player.playRate(montage), 1e-6f, "the rate it was played at");
        assertEquals(0.25f, player.playRate(null), 1e-6f, "and the current one answers the same");

        assertTrue(player.setPlayRate(2f, montage));
        assertEquals(2f, player.playRate(montage), 1e-6f);

        player.terminateAll();
        assertEquals(0f, player.playRate(montage), 0f, "a montage that stopped has no rate, not 1");
    }

    /**
     * Everything that changes what a replicated record would say bumps the version — that is what the component
     * replicating montages asks instead of diffing records every tick. A rate, a pause and a wholesale terminate are
     * all such changes, and none of them used to say so.
     */
    @Test
    void aRateAPauseAndATerminateAreAllPublishedAsChanges() {
        Clip clip = clip("long", 4f);
        Montage montage = plain(clip);
        MontagePlayer player = player(new Library().with(clip), new Recorder());

        MontagePlayer idle = player(new Library().with(clip), new Recorder());
        int quiet = idle.version();
        assertFalse(idle.setPlayRate(2f, null), "nothing is playing");
        idle.setPaused(true, null);
        idle.terminateAll();
        assertEquals(quiet, idle.version(), "and none of the three invented a change");

        player.play(montage);
        int version = player.version();
        assertTrue(player.setPlayRate(2f, montage));
        assertTrue(player.version() > version, "a rate: the record carries it");

        version = player.version();
        player.setPaused(true, montage);
        assertTrue(player.version() > version, "a pause");

        version = player.version();
        player.terminateAll();
        assertTrue(player.version() > version, "and the copies must hear that everything ended");
        assertTrue(player.instances().isEmpty());
    }

    // ---- named windows: what "may this be interrupted now" is read from ----

    /**
     * A named window is open until every play that opened it has closed it.
     *
     * <p>Counted rather than a flag, because two plays may be inside a window of the same name at once — the stages of
     * a combo chain — and the first one to finish must not answer for the other. The failure that shape produces is a
     * character that stops being interruptible while it still is, or stays interruptible for ever; neither throws and
     * neither is visible in a log.
     *
     * <p>The wiring (a montage really closing its windows when it is cut short) is {@code MontageScriptGameTest}'s;
     * this is the arithmetic underneath it, including the two ways it can go wrong that no montage can produce on
     * purpose: a close with no open, and a window with no name.
     */
    @Test
    void aNamedWindowIsOpenUntilEveryPlayThatOpenedItHasClosedIt() {
        MontagePlayer player = new MontagePlayer(new Library());
        assertFalse(player.isWindowOpen("Window"), "nothing has opened anything");

        openWindow(player, 1, "Window");
        assertTrue(player.isWindowOpen("Window"));
        assertFalse(player.isWindowOpen("Other"), "and only the name that was opened");

        openWindow(player, 2, "Window");
        closeWindow(player, 1, "Window");
        assertTrue(player.isWindowOpen("Window"), "the second play still has it open");
        closeWindow(player, 2, "Window");
        assertFalse(player.isWindowOpen("Window"));

        // a close nothing opened leaves it closed rather than owing an open — the state an abandoned dispatcher's end
        // can arrive in. Both halves are asserted: without the first, a count driven to -1 would be invisible here,
        // and the re-open below would be answering "open" off a count of zero while its window is genuinely open
        closeWindow(player, 1, "Window");
        assertFalse(player.isWindowOpen("Window"), "a close with nothing open does not owe an open");
        openWindow(player, 1, "Window");
        assertTrue(player.isWindowOpen("Window"), "and the open after it still counts");
        closeWindow(player, 1, "Window");
        assertFalse(player.isWindowOpen("Window"), "which its own close then balances");

        openWindow(player, 3, "");
        assertFalse(player.isWindowOpen(""), "a window with no name is not a window");

        // and nothing is open once nothing is playing, whatever the counts said. The ordinary path balances itself —
        // a terminate ends the instance's windows and each END decrements — but terminateAll's give-up branch DROPS
        // instances without terminating them, and a count left standing there would make this answer yes for ever: a
        // character permanently interruptible with no montage on it, which nothing else in the game would explain
        openWindow(player, 4, "Window");
        assertTrue(player.isWindowOpen("Window"));
        player.terminateAll();
        assertFalse(
                player.isWindowOpen("Window"),
                "terminateAll left a named window open, so isWindowOpen's promise is not kept");
    }

    /**
     * An instant Montage Notify does not open a window, however it is named.
     *
     * <p>Both notify types broadcast through the one funnel the count hangs off, and only one of them is a window:
     * {@code Montage Notify} is an instant, so it fires once — Unreal's {@code OnPlayMontageNotifyBegin}, with nothing
     * to answer it — and the {@code begin} flag is true for that single crossing.
     *
     * <p>What counting it would do: an author puts a plain Montage Notify named {@code CancelWindow} on any montage of
     * the blueprint — it is offered in the same Add Notify menu, one row above the window — and from the first crossing
     * onward {@code Montage In Window} answers yes for the rest of the entity's life. In a graph that gates a key on
     * that window during an uncancellable montage, the gate is permanently off. Nothing throws and nothing logs; the
     * character just stops obeying its own graph.
     */
    @Test
    void anInstantMontageNotifyOpensNoWindowWhateverItIsNamed() {
        MontagePlayer player = new MontagePlayer(new Library());
        player.broadcastMontageNotify(notifyFire(1, NotifyPhase.POINT), "CancelWindow", true);
        assertFalse(
                player.isWindowOpen("CancelWindow"),
                "an instant notify has no end, so an open it made could never be undone");

        // and it does not disturb a real window of the same name either way round
        openWindow(player, 2, "CancelWindow");
        player.broadcastMontageNotify(notifyFire(1, NotifyPhase.POINT), "CancelWindow", true);
        assertTrue(player.isWindowOpen("CancelWindow"));
        closeWindow(player, 2, "CancelWindow");
        assertFalse(
                player.isWindowOpen("CancelWindow"),
                "the window's own close still ends it, rather than paying off an instant's phantom open");
    }

    private static void openWindow(MontagePlayer player, int montageInstanceId, String name) {
        player.broadcastMontageNotify(notifyFire(montageInstanceId, NotifyPhase.BEGIN), name, true);
    }

    private static void closeWindow(MontagePlayer player, int montageInstanceId, String name) {
        player.broadcastMontageNotify(notifyFire(montageInstanceId, NotifyPhase.END), name, false);
    }

    /**
     * A window that ends exactly on a section boundary must NOT be open for a play that starts at that boundary.
     *
     * <p>{@code isWindowActive} is {@code pos > start && pos <= end} — half-open at the start and closed at the end,
     * which is Unreal's own convention for branching points and is what makes a window whose end sits on a boundary
     * close on its marker rather than one step late. The cost of that closed end is this case: a montage played from
     * the later section begins at a position that is the earlier window's last instant.
     *
     * <p>What it would break: a dodge montage with a cancel window per direction's section, the forward one ending
     * exactly where the back one begins. A back dodge that opened the forward window on its first step would be
     * cancellable from the instant it started — so holding a direction would drop the dodge on frame one, and a
     * buffered attack press would be spent there. Both read as "the interrupt is broken", and neither points at a
     * boundary.
     */
    @Test
    void aWindowEndingOnASectionBoundaryIsNotOpenForAPlayThatStartsThere() {
        Clip clip = clip("dodge", 1f);
        // ends exactly where section B begins
        NotifyEvent window =
                TestNotifies.state(0.2f, 0.3f, "CancelWindow").withTickType(NotifyTickType.BRANCHING_POINT);
        Montage montage = montage(
                "m",
                Montage.DEFAULT_GROUP,
                List.of(slot("DefaultSlot", clip)),
                List.of(new MontageSection("A", 0f), new MontageSection("B", 0.5f)),
                INSTANT,
                LINEAR_QUARTER,
                -1f,
                false,
                window);
        Recorder recorder = new Recorder();
        MontagePlayer player = player(new Library().with(clip), recorder);

        // played from B, which starts at 0.5 — the window's last instant
        MontageInstance instance = player.instance(player.play(montage, "", 1f, montage.sectionStart(1), true));
        assertNotNull(instance);
        assertEquals("B", instance.currentSection());
        for (int i = 0; i < 4; i++) {
            player.advance(STEP);
        }

        for (NotifyFire fire : recorder.fires) {
            assertNotEquals(
                    "CancelWindow",
                    fire.name(),
                    "the earlier section's window fired for a play that never entered it: " + fire.phase() + " at "
                            + fire.ref().atTime());
        }
    }

    /**
     * Two montages nobody renamed are both called "Montage". Named by the reference they were played under, one is
     * not the other; and the same asset saved over (a new object from the library) is still the one playing.
     */
    @Test
    void aMontageIsFoundByTheReferenceItWasPlayedUnderNotByItsName() {
        Clip clip = clip("swing", 1f);
        String refA = "file(a.es_montage)";
        String refB = "file(b.es_montage)";
        Montage a = unrenamed(clip, "groupA");
        Montage b = unrenamed(clip, "groupB");
        Montage aSavedOver = unrenamed(clip, "groupA");
        MontagePlayer player = player(new Library().with(clip), new Recorder());
        player.play(a, refA, 1f, 0f, true);
        player.advance(STEP);

        assertTrue(player.isPlaying(a, refA));
        assertFalse(player.isPlaying(b, refB), "the other unrenamed montage is not the one playing");
        assertFalse(player.isActive(b, refB));
        assertEquals(0f, player.position(b, refB), EPS, "nor has it a position");
        player.stop(0f, b, refB);
        assertTrue(player.isPlaying(a, refA), "and stopping it leaves this one alone");

        assertNotSame(a, aSavedOver);
        assertTrue(player.isPlaying(aSavedOver, refA), "the same asset, saved over, is still the one playing");
        assertEquals(STEP, player.position(aSavedOver, refA), EPS);

        // with no reference on the asking side the Name is all there is to go on, as before
        assertTrue(player.isPlaying(b));
    }

    private static Montage unrenamed(Clip clip, String group) {
        return montage(
                "Montage",
                group,
                List.of(slot("DefaultSlot", clip)),
                Montage.defaultSections(),
                INSTANT,
                LINEAR_QUARTER,
                Montage.BLEND_OUT_TRIGGER_DEFAULT,
                true);
    }

    /**
     * The least a broadcast needs: which play it came from, and which of its moments this is —
     * the phase is what tells a window's two ends from an instant's one crossing, so a helper that
     * always said BEGIN would make every close read as another open.
     */
    private static NotifyFire notifyFire(int montageInstanceId, NotifyPhase phase) {
        NotifyEvent event = TestNotifies.state(0f, 1f, "Window");
        return new NotifyFire(
                new NotifyRef(event, null, "montage", 1f, 0f, false, montageInstanceId),
                phase,
                1f,
                0f,
                false,
                montageInstanceId);
    }
}
