package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlerType;
import com.lowdragmc.entitystudio.core.notify.NotifyHandlers;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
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
     * <p>⚠️ Those two facts are exactly what {@code fireNotify}'s preview gate reads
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
        component.setLiveClip(() -> clipWith(false, NotifyEvent.point(0.5f, "footstep").withArgs(args("foot", "left"))));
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
        component.setLiveClip(() -> clipWith(false, NotifyEvent.point(0.5f, "footstep")));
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
        component.setLiveClip(() -> clipWith(false, NotifyEvent.point(0f, "start")));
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
        component.setLiveClip(() -> clipWith(true, NotifyEvent.point(0.5f, "footstep")));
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
        component.setLiveClip(() -> clipWith(false, NotifyEvent.state(0.3f, 0.2f, "window")));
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
        component.setLiveClip(() -> clipWith(false, NotifyEvent.state(0.3f, 0.5f, "window")));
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
        component.setLiveClip(() -> clipWith(true, NotifyEvent.point(0.5f, "footstep")));
        component.setTime(0f);
        component.play();
        component.advance(0.9f);
        assertEquals(0.9f, component.getTime(), 1e-5f);
    }

    // ---- handlers of their own -----------------------------------------------------------------
    // ⚠️ Every fixture above uses a NAMED notify, which reaches only the listener — so this
    // component's own handler branch (the preview gate, shouldFireInEditor, the failure latch) is
    // not entered by any of them. It is a second copy of AnimGraphInstance.deliverNotify's logic
    // and it does NOT agree with it; the tests below state what this class does.

    /** Writes down what it was handed. */
    private static final class Recorder implements NotifyHandler {
        static final NotifyHandlerType<Recorder> TYPE =
                NotifyHandlers.register("es_test:animation_component_recorder", Recorder::new);
        final List<String> calls = new ArrayList<>();
        Object lastHost;

        @Override public NotifyHandlerType<?> type() { return TYPE; }

        @Override public void notify(NotifyContext ctx) {
            calls.add("POINT:" + ctx.name());
            lastHost = ctx.host();
        }

        @Override public void begin(NotifyContext ctx) { calls.add("BEGIN:" + ctx.name()); }

        @Override public void tick(NotifyContext ctx) { calls.add("TICK:" + ctx.name()); }

        @Override public void end(NotifyContext ctx) { calls.add("END:" + ctx.name() + ":" + ctx.reachedEnd()); }

        @Override public CompoundTag save() { return new CompoundTag(); }

        @Override public void load(CompoundTag tag) { }
    }

    /** Counts, and asks not to be run by an editor — Unreal's {@code bShouldFireInEditor}. */
    private static final class Shy implements NotifyHandler {
        static final NotifyHandlerType<Shy> TYPE = NotifyHandlers.register("es_test:animation_component_shy", Shy::new);
        int calls;

        @Override public NotifyHandlerType<?> type() { return TYPE; }

        @Override public boolean shouldFireInEditor() { return false; }

        @Override public void notify(NotifyContext ctx) { calls++; }

        @Override public CompoundTag save() { return new CompoundTag(); }

        @Override public void load(CompoundTag tag) { }
    }

    /** A handler on a clip playing in the world runs, and is told what it is playing on. */
    @Test
    void aHandlerOnAClipInTheWorldRunsAndIsToldItsOwner() {
        Recorder handler = new Recorder();
        AnimationComponent world = playing(false,
                clipWith(false, NotifyEvent.point(0.5f, "footstep").withHandler(handler)));

        world.advance(0.6f);

        assertEquals(List.of("POINT:footstep"), handler.calls);
        assertSame(world.owner(), handler.lastHost);
    }

    /**
     * The preview gate has two halves and either one closes it: a tree that is the editor's, and a
     * live clip document — which is a preview whatever tree it is on, because a document is being
     * scrubbed by an author.
     */
    @Test
    void aPreviewSkipsAHandlerThatSaysNotInTheEditorAndTheWorldRunsIt() {
        Shy shy = new Shy();
        AnimationComponent editorTree = playing(true,
                clipWith(false, NotifyEvent.point(0.5f, "hit").withHandler(shy)));
        editorTree.advance(0.6f);
        assertEquals(0, shy.calls, "an editor tree is a preview");

        AnimationComponent document = mounted();
        document.setLiveClip(() -> clipWith(false, NotifyEvent.point(0.5f, "hit").withHandler(shy)));
        document.setTime(0f);
        document.play();
        document.advance(0.6f);
        assertEquals(0, shy.calls, "and so is a live clip");

        AnimationComponent world = playing(false,
                clipWith(false, NotifyEvent.point(0.5f, "hit").withHandler(shy)));
        world.advance(0.6f);
        assertEquals(1, shy.calls, "in the world it runs");
    }

    /**
     * The same rule as {@code AnimGraphInstance.deliverNotify}, on this component's own delivery:
     * a handler that throws is muted <b>per kind</b> after one complaint — a throwing footstep does
     * not silence the damage window beside it — and a muted kind is still told the <b>END</b> of a
     * window it had open, so nothing is left open for good. ⚠️ Before this test existed the
     * component latched the whole component, END included, and nothing noticed.
     */
    @Test
    void aThrowingHandlerIsMutedPerKindAndStillHearsTheEndItOwed() {
        List<String> bombCalls = new ArrayList<>();
        NotifyHandler bomb = new NotifyHandler() {
            @Override public NotifyHandlerType<?> type() {
                return NotifyHandlers.register("es_test:animation_component_bomb", () -> this);
            }

            @Override public void notify(NotifyContext ctx) {
                bombCalls.add("POINT:" + ctx.name());
                throw new IllegalStateException("boom");
            }

            @Override public void begin(NotifyContext ctx) { bombCalls.add("BEGIN:" + ctx.name()); }

            @Override public void tick(NotifyContext ctx) { bombCalls.add("TICK:" + ctx.name()); }

            @Override public void end(NotifyContext ctx) { bombCalls.add("END:" + ctx.name()); }

            @Override public CompoundTag save() { return new CompoundTag(); }

            @Override public void load(CompoundTag tag) { }
        };
        Recorder other = new Recorder();
        AnimationComponent world = playing(false, clipWith(false,
                NotifyEvent.state(0.1f, 0.3f, "w").withHandler(bomb),
                NotifyEvent.point(0.2f, "boom").withHandler(bomb),
                NotifyEvent.point(0.6f, "again").withHandler(bomb),
                NotifyEvent.point(0.8f, "calm").withHandler(other)));
        List<String> fired = listen(world);

        assertDoesNotThrow(() -> {
            world.advance(0.15f);   // w begins and ticks
            world.advance(0.15f);   // "boom" throws
            world.advance(0.2f);
            world.advance(0.2f);    // w's window is behind the playhead, and "again" is crossed
            world.advance(0.2f);    // "calm" is crossed
        });

        assertEquals(List.of("BEGIN:w", "TICK:w", "POINT:boom", "END:w"), bombCalls,
                "one throw, then only the end of the window it had open — 'again' is muted");
        assertFalse(other.calls.isEmpty(),
                "and an unrelated kind on the same component is untouched: " + other.calls);
        assertTrue(fired.contains("again") && fired.contains("calm"),
                "while every delivery still reached the listener: " + fired);
        assertTrue(fired.contains("w:END"));
    }

    /** A one-key argument compound, so a fixture can say what it is carrying. */
    private static CompoundTag args(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }

}
