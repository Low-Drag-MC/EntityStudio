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
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    private static AnimationComponent mounted() {
        Skeleton skeleton = oneJoint();
        PrefabAssets.Resolver resolver = new PrefabAssets.Resolver() {
            @Nullable @Override public Mesh mesh(String ref) { return null; }
            @Nullable @Override public MaterialData material(String ref) { return null; }
            @Nullable @Override public Clip clip(String ref) { return null; }
            @Nullable @Override public Skeleton skeleton(String ref) { return "sk".equals(ref) ? skeleton : null; }
            @Nullable @Override public BlendSpace blendSpace(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintIr(String ref) { return null; }
            @Nullable @Override public CompoundTag blueprintEventGraph(String ref) { return null; }
            @Nullable @Override public ESObject prefabTemplate(ResourceLocation ref) { return null; }
        };
        ESObject root = new ESObject("Root");
        PrefabInstance.in(resolver).editor(true).adopt(root);
        AnimationComponent component = new AnimationComponent();
        root.addComponent(component);
        component.setSkeletonRef("sk");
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

    /** A one-key argument compound, so a fixture can say what it is carrying. */
    private static CompoundTag args(String key, String value) {
        CompoundTag tag = new CompoundTag();
        tag.putString(key, value);
        return tag;
    }

}
