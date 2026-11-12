package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.shortId;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>A single clip player's section</b> — the animation component, below the Pose Source section every pose source
 * has: which clip, whether it resolved and on which rig, where its playhead is, and the notify states it has open.
 *
 * <p>Unreal's {@code showdebug animation} for a skeletal mesh playing one animation: the sequence player's line
 * ({@code AnimNode_SequencePlayer.cpp:145-152}, {@code ('Walk' Play Time: 1.230)}) and the instance's
 * {@code Active Notify States: N} with each one's name, class and duration ({@code AnimInstance.cpp:1528-1546}).
 * Where Unreal stops at the play time, this gives the length, the rate and whether it loops beside it — the three
 * things that decide where the playhead goes next — and says why a body stands in its bind pose when the clip or
 * the rig did not resolve, which Unreal's line writes only as {@code NULL}.
 *
 * <p>Client only, and said so by the tab: the server does not run poses (doc 16 §4.1), and the playhead is not
 * replicated — this machine's copy is the one the body is drawn from.
 */
public final class AnimationDebugger implements ComponentDebugger<AnimationComponent> {

    public static final AnimationDebugger INSTANCE = new AnimationDebugger();

    private AnimationDebugger() {}

    /**
     * What the section says, as plain data — what {@link #describe} reads off the component, and what a test
     * builds by hand.
     *
     * @param clip          the clip reference; empty for none
     * @param skeleton      the skeleton reference; empty when none is stated
     * @param attempted     whether the current clip reference has been looked up at all
     * @param clipFound     whether the clip resolved
     * @param skeletonFound whether the skeleton resolved
     * @param playing       whether the playhead is advancing
     * @param time          the playhead, seconds
     * @param length        the clip's length, seconds
     * @param rate          the play rate
     * @param loop          whether the clip loops
     * @param tracks        how many tracks the clip has
     * @param boundTracks   how many of them found a joint of the skeleton by name
     * @param open          the notify states whose window is open
     */
    public record Playback(
            String clip,
            String skeleton,
            boolean attempted,
            boolean clipFound,
            boolean skeletonFound,
            boolean playing,
            float time,
            float length,
            float rate,
            boolean loop,
            int tracks,
            int boundTracks,
            List<OpenState> open) {

        public Playback {
            open = List.copyOf(open);
        }
    }

    /**
     * One notify state between its begin and its end.
     *
     * @param label    what the timeline writes on its bar
     * @param type     its type's id
     * @param duration how long its window is, seconds
     */
    public record OpenState(String label, String type, float duration) {}

    @Override
    public String titleKey() {
        return "es.debugger.section.animation";
    }

    @Override
    public void describe(DebugContext<AnimationComponent> context, List<DebugLine> into) {
        AnimationComponent component = context.local();
        if (component != null) {
            lines(playback(component), into);
        }
    }

    /** One line — the clip and where its playhead is; a body can carry several clip players. */
    @Override
    public void describeBrief(DebugContext<AnimationComponent> context, List<DebugLine> into) {
        AnimationComponent component = context.local();
        if (component != null) {
            brief(playback(component), into);
        }
    }

    /**
     * Reads the component without resolving anything — what {@link #describe} shows.
     *
     * <p>⚠️ The open states are found by walking the clip's notifies only when a window is open, which is rarely
     * and briefly: a frame of a clip with none open costs one count.
     */
    public static Playback playback(AnimationComponent component) {
        Clip clip = component.resolvedClip();
        List<OpenState> open = new ArrayList<>();
        if (clip != null && component.openNotifyStateCount() > 0) {
            for (int i = 0; i < clip.notifyCount(); i++) {
                NotifyEvent event = clip.notify(i);
                if (event.isState() && component.isNotifyStateOpen(event)) {
                    open.add(new OpenState(event.label(), event.type().id(), event.duration()));
                }
            }
        }
        return new Playback(
                component.clipName(),
                component.skeletonRef(),
                component.resolveAttempted(),
                clip != null,
                component.poseSkeleton() != null,
                component.isPlaying(),
                component.getTime(),
                clip == null ? 0f : clip.duration(),
                component.playRate(),
                clip != null && clip.loop(),
                clip == null ? 0 : clip.trackCount(),
                component.boundTrackCount(),
                open);
    }

    /**
     * {@code F3 + E}'s line, from plain data — what {@link #describeBrief} says: {@code walk  playing  1.23 / 2.00s
     * ×1  loop}, or which reference did not resolve.
     */
    public static void brief(Playback playback, List<DebugLine> into) {
        if (playback.clip().isEmpty()) {
            into.add(new DebugLine("  no clip — the body holds its bind pose", DIM));
            return;
        }
        String name = "  " + shortId(playback.clip());
        if (!playback.attempted()) {
            into.add(new DebugLine(name + "  not looked up yet", DIM));
        } else if (!playback.clipFound()) {
            into.add(new DebugLine(name + "  missing (retrying)", BAD));
        } else if (playback.skeleton().isEmpty()) {
            into.add(new DebugLine(name + "  no skeleton stated", BAD));
        } else if (!playback.skeletonFound()) {
            into.add(new DebugLine(name + "  skeleton " + shortId(playback.skeleton()) + " missing (retrying)", BAD));
        } else {
            into.add(new DebugLine(name + "  " + playhead(playback), playheadColour(playback)));
        }
    }

    /** The window's lines, from plain data — what {@link #describe} says, callable without a component. */
    public static void lines(Playback playback, List<DebugLine> into) {
        if (playback.clip().isEmpty()) {
            into.add(new DebugLine("Clip  (none)", HEADING));
            into.add(new DebugLine("  nothing assigned — the body holds its bind pose", DIM));
            return;
        }
        String name = shortId(playback.clip());
        if (!playback.attempted()) {
            into.add(new DebugLine("Clip  " + name, HEADING));
            into.add(new DebugLine("  not looked up yet", DIM));
            return;
        }
        // ⚠️ "missing" and not "not loaded": the lookup is retried, backing off (AssetRetry), so a library that
        // indexes late still gets there — and one that never will is worth the colour
        into.add(new DebugLine(
                "Clip  " + name + (playback.clipFound() ? "" : "  missing (retrying)"),
                playback.clipFound() ? HEADING : BAD));
        if (!playback.clipFound()) {
            into.add(new DebugLine("  not in this client's library", BAD));
        }
        if (playback.skeleton().isEmpty()) {
            // a clip is skeleton-independent (doc 05 §1): which rig it poses is stated, never guessed
            into.add(new DebugLine("  no skeleton stated — a clip is never put on a rig by guessing", BAD));
        } else if (!playback.skeletonFound()) {
            into.add(new DebugLine("  skeleton " + shortId(playback.skeleton()) + " missing (retrying)", BAD));
        }
        if (!playback.clipFound() || !playback.skeletonFound()) {
            return;
        }
        into.add(new DebugLine("  " + playhead(playback), playheadColour(playback)));
        // ⚠️ a track naming a joint this rig does not have is skipped, not an error (Unity's late binding) —
        // often a helper joint nothing hangs off, sometimes a rename that broke the clip
        into.add(new DebugLine(
                "  " + playback.boundTracks() + " of " + playback.tracks() + " tracks bound to "
                        + shortId(playback.skeleton()) + "'s joints",
                playback.boundTracks() < playback.tracks() ? MODIFIED : DIM));
        if (!playback.open().isEmpty()) {
            into.add(new DebugLine("Notify states open: " + playback.open().size(), HEADING));
            for (OpenState state : playback.open()) {
                into.add(new DebugLine(
                        "  " + state.label() + (state.label().equals(state.type()) ? "" : "  " + state.type()) + "  "
                                + fixed(state.duration()) + "s",
                        WHITE));
            }
        }
    }

    /** {@code playing  1.23 / 2.00s  ×1  loop} — where it is, where it ends, how fast it gets there. */
    private static String playhead(Playback playback) {
        String state;
        if (playback.playing()) {
            state = "playing";
        } else if (!playback.loop() && playback.time() >= playback.length()) {
            // a clip that does not loop stops itself at its end: done, not paused
            state = "finished";
        } else {
            state = "paused";
        }
        return state + "  " + fixed(playback.time()) + " / " + fixed(playback.length()) + "s  ×"
                + number(playback.rate()) + (playback.loop() ? "  loop" : "");
    }

    /** Quiet while it stands still; a rate that is not 1 is worth a colour — something set it. */
    private static int playheadColour(Playback playback) {
        return !playback.playing() ? DIM : playback.rate() != 1f ? MODIFIED : WHITE;
    }
}
