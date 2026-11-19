package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * Play Sequence: begins a playback set up by Create Sequence Playback and the nodes after it, and waits for what
 * becomes of it — On Finished when it has played to its end, On Stopped when it ended any other way, On Event each time
 * its event tracks say something.
 *
 * <p>The server's alone, as the playback is: on a client the call is skipped and only Then goes on.
 *
 * <p>One of On Finished and On Stopped is said, once — neither when what plays it goes first, which is not an end the
 * script is there to hear. A playback that could not begin, or was over the moment it began, is said a tenth of a
 * second later, so Then has gone on first and a script that plays again from On Stopped plays again at that pace rather
 * than inside its own answer.
 *
 * <p>Each Play Sequence is a playing of its own: the same playback played twice plays twice, side by side.
 *
 * @implNote Unreal has no such node: its Blueprint creates a player, calls {@code Play} and binds the player's
 *     {@code OnFinished} / {@code OnStop} delegates. This is those three as the one async node the rest of our scripts
 *     use for "do it and tell me how it ended" (AI MoveTo, Play Montage). Not as Unreal's: there a playback that plays
 *     out says {@code OnStop} and then {@code OnFinished}, here one or the other (doc 69 §17.4).
 */
@ScriptClass(category = "es_sequence")
public final class PlaySequenceTask implements ScriptTask {

    /**
     * What each output hands over.
     *
     * @param eventName on On Event, what the sequence said; empty on the others
     * @param object    on On Event, the name of the sequence's object whose track said it; empty for one the
     *                  sequence itself said
     */
    @ScriptStruct
    @ScriptClass(category = "es_sequence")
    public record SequenceNotice(@ScriptProperty String eventName, @ScriptProperty String object) {
        public static final SequenceNotice NONE = new SequenceNotice("", "");
    }

    /** It played to its end. */
    @ScriptDelegate
    public final MulticastDelegate<SequenceNotice> onFinished = new MulticastDelegate<>();

    /**
     * It ended before its end: stopped, a track of it failed, its level went — or it could not begin at all, with no
     * such sequence to play.
     */
    @ScriptDelegate
    public final MulticastDelegate<SequenceNotice> onStopped = new MulticastDelegate<>();

    /** One of its event tracks said something: Event Name says what, Object whose track it was. */
    @ScriptDelegate
    public final MulticastDelegate<SequenceNotice> onEvent = new MulticastDelegate<>();

    /** How much later an end known at once is said, seconds: as AI MoveTo's. */
    private static final float SOON = 0.1f;

    private final ScriptTaskHost host;

    @Nullable
    private final ScriptContext context;

    @Nullable
    private final SequencePlayback playback;

    private final boolean stopWhenOwnerEnds;

    @Nullable
    private SequencePlayer player;

    private boolean ended;

    /** Inside {@link #activate}: an end heard there is kept for after it. */
    private boolean starting;

    @Nullable
    private Boolean endedWhileStarting;

    private final Consumer<SequenceEvent> hears = this::heard;
    private final Consumer<Boolean> awaits = this::over;

    @Nullable
    private ESTimers timers;

    private ESTimers.Handle soon = ESTimers.Handle.NONE;

    private PlaySequenceTask(
            ScriptTaskHost host,
            @Nullable ScriptContext context,
            @Nullable SequencePlayback playback,
            boolean stopWhenOwnerEnds) {
        this.host = host;
        this.context = context;
        this.playback = playback;
        this.stopWhenOwnerEnds = stopWhenOwnerEnds;
    }

    /**
     * Begins a playback and waits for how it ends.
     *
     * @param host              the run holding it
     * @param context           the run
     * @param playback          the playback, as Create Sequence Playback made it and the nodes after it set it up
     * @param stopWhenOwnerEnds stop the sequence when what plays it goes before it is over: the script's object
     *                          destroyed, the ability ended. Off, it plays on by itself
     * @return the task
     */
    @ScriptCallable(
            name = "playSequence",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"cutscene", "cinematic", "finisher", "start", "sequence"})
    public static PlaySequenceTask playSequence(
            @ScriptPin(hidden = true) ScriptTaskHost host,
            ScriptContext context,
            @Nullable SequencePlayback playback,
            @ScriptPin(defaultValue = "true") boolean stopWhenOwnerEnds) {
        return new PlaySequenceTask(host, context, playback, stopWhenOwnerEnds);
    }

    /**
     * The sequence as it plays: what Pause Sequence, Stop Sequence, Get Sequence Time and the nodes beside them are
     * given. Nothing when it could not begin.
     */
    @Nullable
    @ScriptProperty
    public SequencePlayer player() {
        return player;
    }

    @Override
    public void activate() {
        if (playback == null) {
            endSoon(false);
            return;
        }
        // Listening as it begins, so what it says at its very first moment is heard — and as this playing's alone: the
        // playback is a handle a script may keep and play again, and listeners left on it would hear that playing too.
        starting = true;
        try {
            player = playback.start(hears, awaits);
        } finally {
            starting = false;
        }
        if (ended) {
            // what plays it went while it was beginning (its first moment said something that ended the owner): the
            // cancel had no playing to stop yet
            detach();
            if (stopWhenOwnerEnds && player != null && !player.isFinished()) {
                player.stop();
            }
        } else if (player == null) {
            endSoon(false);
        } else if (endedWhileStarting != null) {
            endSoon(endedWhileStarting);
        }
    }

    private void heard(SequenceEvent event) {
        if (player == null) {
            // said at its first moment, before the start has handed the playing back: steered from here all the same
            player = event.player();
        }
        if (!ended) {
            onEvent.broadcast(new SequenceNotice(
                    event.name(), event.binding() == null ? "" : event.binding().name()));
        }
    }

    private void over(boolean completed) {
        if (starting) {
            endedWhileStarting = completed;
        } else {
            end(completed);
        }
    }

    /** An end known at once, said {@link #SOON} later on the script's timers — at once with none to wait on. */
    private void endSoon(boolean completed) {
        PrefabInstance tree = context == null ? null : context.tree();
        if (tree == null) {
            end(completed);
            return;
        }
        timers = tree.timers();
        soon = timers.set(this, SOON, () -> end(completed));
    }

    private void end(boolean completed) {
        if (ended) {
            return;
        }
        ended = true;
        detach();
        (completed ? onFinished : onStopped).broadcast(SequenceNotice.NONE);
        host.endTask(this);
    }

    /** Lets go of the playback, and stops it when it was asked to end with its owner. */
    @Override
    public void cancel() {
        boolean was = ended;
        ended = true;
        detach();
        if (timers != null) {
            timers.clear(soon);
        }
        if (!was && stopWhenOwnerEnds && player != null && !player.isFinished()) {
            player.stop();
        }
    }

    private void detach() {
        if (player != null) {
            player.stopHearing(hears);
            player.stopAwaiting(awaits);
        }
    }
}
