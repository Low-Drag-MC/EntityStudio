package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.TestNotifies;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Notifies delivered by the single-clip player — what lights the marker in the clip editor's
 * timeline while the preview plays.
 *
 * <p>The rule itself is {@code Clip.collectNotifies}, deliberately: a preview that decided for
 * itself when a notify "counts as crossed" would drift from what the graph does in the world, and
 * an author would tune a footstep against a preview that lies.
 */
class AnimationComponentEventTest {

    private static Skeleton oneJoint() {
        return new Skeleton(new Joint[]{new Joint("Root", -1)}, new LocalPose(1));
    }

    private static Clip clipWith(boolean loop, NotifyEvent... notifies) {
        return new Clip("c", 1f, loop,
                new Track[]{new Track("Root", TrackPath.TRANSLATION, Interpolation.LINEAR,
                        new float[]{0f, 1f}, new float[]{0, 0, 0, 0, 0, 0})},
                notifies, null);
    }

    /**
     * What {@code ClipDocument.toAsset} hands the preview: a <b>new</b> {@link Clip} on every read,
     * carrying the <b>same</b> events — and so the same event ids, which is what a window is known
     * by across two reads. A supplier that minted fresh ids per read would end and re-begin every
     * window on every rebuild, and no document does that.
     */
    private static java.util.function.Supplier<Clip> liveClip(boolean loop, NotifyEvent... notifies) {
        return () -> clipWith(loop, notifies);
    }

    private static PrefabAssets.Resolver library(Skeleton skeleton, @Nullable Clip named) {
        return new PrefabAssets.Resolver() {
            @Nullable @Override public Mesh mesh(String ref) { return null; }
            @Nullable @Override public MaterialData material(String ref) { return null; }
            @Nullable @Override public Clip clip(String ref) { return "c".equals(ref) ? named : null; }
            @Nullable @Override public Skeleton skeleton(String ref) { return "sk".equals(ref) ? skeleton : null; }
            @Nullable @Override public BlendSpace blendSpace(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintIr(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintEventGraph(String ref) { return null; }
            @Nullable @Override public ESObject prefabTemplate(ResourceLocation ref) { return null; }
        };
    }

    private static AnimationComponent mounted() {
        ESObject root = new ESObject("Root");
        PrefabInstance.in(library(oneJoint(), null)).editor(true).adopt(root);
        AnimationComponent component = new AnimationComponent();
        root.addComponent(component);
        component.setSkeletonRef("sk");
        return component;
    }

    /**
     * The same component with its clip named by <b>reference</b> rather than installed as a live
     * document, on a tree that is or is not the editor's, already playing from 0.
     *
     * <p>⚠️ Those two facts are exactly what the preview gate reads
     * ({@code liveClip != null || tree.isEditor()}), and {@link #mounted} is on the preview side of
     * <b>both</b> — so nothing built through it can tell the gate's halves apart, or reach the
     * world branch at all.
     */
    private static AnimationComponent playing(boolean editor, Clip clip) {
        ESObject root = new ESObject("Root");
        PrefabInstance.in(library(oneJoint(), clip)).editor(editor).adopt(root);
        AnimationComponent component = new AnimationComponent();
        root.addComponent(component);
        component.setSkeletonRef("sk");
        component.setClipName("c");
        component.setTime(0f);
        component.play();
        return component;
    }

    private static List<String> listen(AnimationComponent component) {
        List<String> fired = new ArrayList<>();
        component.setNotifyListener(fire -> fired.add(fire.phase() == NotifyPhase.POINT ? fire.name()
                : fire.name() + ":" + fire.phase()));
        return fired;
    }

    @Test
    void playingAcrossANotifyFiresItOnce() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(false, TestNotifies.point(0.5f, "footstep")));
        List<String> fired = listen(component);
        component.setTime(0f);
        component.play();

        component.advance(0.25f);
        assertTrue(fired.isEmpty(), "the playhead has not reached it yet");

        component.advance(0.35f);
        assertEquals(List.of("footstep"), fired);

        component.advance(0.35f);
        assertEquals(List.of("footstep"), fired, "and it does not fire again on the way past");
    }

    /**
     * Scrubbing is looking, not playing.
     *
     * <p>Dragging the playhead across a footstep must not stamp a footprint — Unreal's scrub does not
     * fire notifies either. This is also what keeps the editor honest while paused: the preview panel
     * calls {@code setTime} every single tick when the transport is stopped, so a {@code setTime}
     * that fired would light every notify the moment you paused on one.
     */
    @Test
    void scrubbingFiresNothing() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(false, TestNotifies.point(0.5f, "footstep")));
        List<String> fired = listen(component);

        component.setTime(0f);
        component.setTime(0.9f);
        component.setTime(0.2f);
        component.setTime(0.9f);

        assertTrue(fired.isEmpty());
    }

    /**
     * A notify at exactly t=0 fires when playback starts.
     *
     * <p>The window is half-open, {@code (prev, cur]}, so the first frame after the playhead is set
     * has to start fractionally below it or an event sitting on the start time can never be inside
     * one — the same nudge {@code SequencePlayerNode} makes with {@code justReset}.
     */
    @Test
    void aNotifyAtTheStartFiresWhenPlaybackBegins() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(false, TestNotifies.point(0f, "start")));
        List<String> fired = listen(component);
        component.setTime(0f);
        component.play();

        component.advance(0.1f);

        assertEquals(List.of("start"), fired);
    }

    /** A looping clip fires once per lap, which is the whole reason the raw playhead is monotonic. */
    @Test
    void aLoopingClipFiresOncePerLap() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(true, TestNotifies.point(0.5f, "footstep")));
        List<String> fired = listen(component);
        component.setTime(0f);
        component.play();

        for (int i = 0; i < 30; i++) {
            component.advance(0.1f);   // 3 seconds of a 1s loop
        }

        assertEquals(3, fired.size(), "three laps, three footsteps");
    }

    /** A window begins, ticks while the preview is inside it, and ends — what keeps its bar lit. */
    @Test
    void aWindowBeginsTicksAndEnds() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(false, TestNotifies.state(0.3f, 0.2f, "window")));
        List<String> fired = listen(component);
        component.setTime(0f);
        component.play();

        component.advance(0.2f);   // 0.2
        assertTrue(fired.isEmpty());
        component.advance(0.2f);   // 0.4
        assertEquals(List.of("window:BEGIN", "window:TICK"), fired);
        component.advance(0.2f);   // 0.6
        component.advance(0.2f);   // 0.8
        assertEquals(List.of("window:BEGIN", "window:TICK", "window:TICK", "window:END"), fired);
    }

    /** The transport's Stop cuts an open window short rather than leaving its bar lit. */
    @Test
    void stopCutsAnOpenWindowShort() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(false, TestNotifies.state(0.3f, 0.5f, "window")));
        List<NotifyFire> fires = new ArrayList<>();
        component.setNotifyListener(fires::add);
        component.setTime(0f);
        component.play();
        component.advance(0.4f);
        component.stop();
        NotifyFire last = fires.get(fires.size() - 1);
        assertEquals(NotifyPhase.END, last.phase());
        assertTrue(!last.reachedEnd());
    }

    /** No listener is the normal case — a clip in the world has nobody watching. */
    @Test
    void aComponentWithNoListenerJustPlays() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(true, TestNotifies.point(0.5f, "footstep")));
        component.setTime(0f);
        component.play();
        assertDoesNotThrow(() -> component.advance(0.9f));
        assertEquals(0.9f, component.getTime(), 1e-5f);
    }

    /** Replacing the listener stops the old one hearing anything — the preview panel swaps documents. */
    @Test
    void replacingTheListenerUnhooksTheOldOne() {
        AnimationComponent component = mounted();
        component.setLiveClip(liveClip(false, TestNotifies.point(0.5f, "footstep")));
        List<String> first = listen(component);
        List<String> second = listen(component);
        component.setTime(0f);
        component.play();
        component.advance(0.6f);
        assertTrue(first.isEmpty(), "the replaced listener heard nothing");
        assertEquals(List.of("footstep"), second);
    }

    // ---- types of their own -----------------------------------------------------------------------
    // ⚠️ Every fixture above uses a NAMED notify, which reaches only the listener — so the typed
    // path (the preview gate, Fire In Editor, a throwing type) is not entered by any of them.

    /** A typed notify on a clip playing in the world runs, and is told what it is playing on. */
    @Test
    void aTypedNotifyOnAClipInTheWorldRunsAndIsToldItsOwner() {
        TestNotifies.Recording recorder = new TestNotifies.Recording("footstep");
        AnimationComponent world = playing(false, clipWith(false, TestNotifies.point(0.5f, recorder)));

        world.advance(0.6f);

        assertEquals(List.of("POINT:footstep"), recorder.calls);
        assertSame(world.owner(), recorder.lastHost);
        assertTrue(recorder.contexts.get(0).namedTarget() == null, "no Event Graph here to send a named one to");
    }

    /**
     * The preview gate has two halves and either one closes it: a tree that is the editor's, and a
     * live clip document — which is a preview whatever tree it is on, because a document is being
     * scrubbed by an author. What it gates is the event's Fire In Editor.
     */
    @Test
    void aPreviewSkipsAnEventThatSaysNotInTheEditorAndTheWorldRunsIt() {
        TestNotifies.Recording shy = new TestNotifies.Recording("hit");
        AnimationComponent editorTree = playing(true,
                clipWith(false, TestNotifies.point(0.5f, shy).withFireInEditor(false)));
        editorTree.advance(0.6f);
        assertEquals(0, shy.calls.size(), "an editor tree is a preview");

        AnimationComponent document = mounted();
        document.setLiveClip(liveClip(false, TestNotifies.point(0.5f, shy).withFireInEditor(false)));
        document.setTime(0f);
        document.play();
        document.advance(0.6f);
        assertEquals(0, shy.calls.size(), "and so is a live clip");

        AnimationComponent world = playing(false,
                clipWith(false, TestNotifies.point(0.5f, shy).withFireInEditor(false)));
        world.advance(0.6f);
        assertEquals(1, shy.calls.size(), "in the world it runs");
    }

    /**
     * The same rule as the graph's dispatcher, on this component's own delivery: a type that
     * throws is logged once and kept — the window it had open is still ended, the notify after it
     * still fires, and every delivery still reaches the listener.
     */
    @Test
    void aThrowingTypeIsSurvivedAndStillHearsTheEndItOwed() {
        TestNotifies.Bomb bomb = new TestNotifies.Bomb();
        TestNotifies.InstantBomb instant = new TestNotifies.InstantBomb();
        TestNotifies.Recording other = new TestNotifies.Recording("calm");
        AnimationComponent world = playing(false, clipWith(false,
                TestNotifies.state(0.1f, 0.3f, bomb),
                TestNotifies.point(0.2f, instant),
                TestNotifies.point(0.6f, instant),
                TestNotifies.point(0.8f, other)));
        List<String> fired = listen(world);

        assertDoesNotThrow(() -> {
            world.advance(0.15f);   // w begins and ticks
            world.advance(0.15f);   // the instant throws
            world.advance(0.2f);
            world.advance(0.2f);    // w's window is behind the playhead, and the instant is crossed again
            world.advance(0.2f);    // "calm" is crossed
        });

        assertEquals("END:es_test:bomb:true", bomb.calls.get(bomb.calls.size() - 1),
                "the window it had open was ended: " + bomb.calls);
        assertEquals(2, instant.calls, "a throwing instant is still called next time");
        assertEquals(List.of("POINT:calm"), other.calls, "and an unrelated type on the same component is untouched");
        assertTrue(fired.contains("es_test:instant_bomb") && fired.contains("calm"),
                "while every delivery still reached the listener: " + fired);
        assertTrue(fired.contains("es_test:bomb:END"));
    }
}
