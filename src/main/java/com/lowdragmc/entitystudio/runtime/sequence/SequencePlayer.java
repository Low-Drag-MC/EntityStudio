package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * One playing of a {@link Sequence}: who its slots stand for, where it is laid out from, how far in it is. Made by
 * {@link Sequences#play}; held on to for as long as the caller wants to steer it.
 *
 * <p>There is one on the server, which is where the time is kept — advanced a tick at a time with its level, so a
 * frozen or lagging server takes the sequence with it — and one on each client near enough to see it, told where the
 * server's is and evaluating on its own frames in between. Each side plays the tracks that are its own to play: a
 * server moves and animates entities and says the events, a client moves what only it has and cuts its viewer's camera.
 *
 * <p>To a script it is the handle Play Sequence hands back, on the server: the one place a script comes by it, and the
 * one place it is steered — a client's copy follows its server.
 *
 * @implNote Unreal's {@code UMovieSceneSequencePlayer} with a replicated {@code ALevelSequenceActor}: the server's time
 *     is sent, never the result, and each machine evaluates the tracks that are its own. Steering kept from Unreal:
 *     pause, resume, stop where it is ({@code StopAtCurrentTime}), jump ({@code SetPlaybackPosition} by {@code Jump})
 *     and rate; no looping, playing backwards or playing to a mark (doc 69 §17.4).
 */
@ScriptClass(category = "es_sequence")
public final class SequencePlayer {

    public enum Status {
        PLAYING,
        PAUSED,
        FINISHED
    }

    /** Before the first evaluation: earlier than any moment, so what is keyed at 0 is played through. */
    private static final float NOT_YET = -1f;

    private final int id;
    private final Sequence sequence;
    private final String ref;
    private final Level level;
    private final SequenceOrigin origin;
    private final boolean viewer;
    private final Map<UUID, SequenceTarget> targets = new LinkedHashMap<>();
    private final List<UUID> viewers = new ArrayList<>();
    private final List<TrackRuntime> runtimes = new ArrayList<>();
    private final List<PrefabInstance> localSpawns = new ArrayList<>();
    private final List<Entity> spawned = new ArrayList<>();
    private final Map<String, List<Consumer<SequenceEvent>>> listeners = new HashMap<>();
    private final List<Consumer<SequenceEvent>> everyEvent = new ArrayList<>();
    private final List<Consumer<Boolean>> finished = new ArrayList<>();

    private Status status = Status.PLAYING;
    private boolean playedOut;
    private float time;
    private float rate = 1f;
    private float evaluated = NOT_YET;
    private float approach;
    private boolean heldAtEnd;
    private final java.util.Set<UUID> protect = new java.util.HashSet<>();

    private boolean evaluating;

    /** Where a listener asked to seek from inside an evaluation; below 0 for nowhere. */
    private float pendingSeek = -1f;

    /** Seeks so far: sent with where the playback is, which is how a client tells a seek from being put in step. */
    private int seeks;

    /** Who was told this playback began: they hear its every change and its end, wherever they have gone since. */
    private final List<UUID> told = new ArrayList<>();

    /** A client's clock: where the server said the sequence was, and this client's tick count when it said so. */
    private float syncedTime;

    private double syncedTick;

    SequencePlayer(int id, Sequence sequence, String ref, Level level, SequenceOrigin origin, boolean viewer) {
        this.id = id;
        // a disabled binding is not in what is played, on either side
        this.sequence = sequence.played();
        this.ref = ref;
        this.level = level;
        this.origin = origin;
        this.viewer = viewer;
    }

    /** The same number on the server and on every client it was told to. */
    public int id() {
        return id;
    }

    public Sequence sequence() {
        return sequence;
    }

    /** The sequence's library name, or empty for one played without a name. */
    public String ref() {
        return ref;
    }

    public Level level() {
        return level;
    }

    public boolean isClient() {
        return level.isClientSide();
    }

    public SequenceOrigin origin() {
        return origin;
    }

    /** On a client: whether this playback's camera is this player's to look through. */
    public boolean isViewer() {
        return viewer;
    }

    /** Seconds over which a body is brought from where it stood onto its transform track at the start; 0 = at once. */
    public float approach() {
        return approach;
    }

    /** {@link SequencePlayback#heldAtEnd}. */
    void heldAtEnd(boolean held) {
        this.heldAtEnd = held;
    }

    void approach(float seconds) {
        this.approach = Math.max(0f, seconds);
    }

    void protect(UUID binding) {
        protect.add(binding);
    }

    /**
     * Whether {@code entity} fills a slot the sequence moves or animates. Such a body does not move itself, and on its
     * own player's client is not predicted either.
     */
    public boolean holds(Entity entity) {
        if (status == Status.FINISHED) {
            return false;
        }
        for (SequenceBinding binding : sequence.bindings()) {
            SequenceTarget target = targets.get(binding.id());
            if (target != null
                    && target.local() == null
                    && target.entity() == entity
                    && SequenceHold.controls(binding)) {
                return true;
            }
        }
        return false;
    }

    /** Who a slot stands for; null for one nobody filled, or filled on the other side only. */
    @Nullable
    public SequenceTarget target(UUID binding) {
        return targets.get(binding);
    }

    @Nullable
    public SequenceTarget target(String binding) {
        SequenceBinding found = sequence.binding(binding);
        return found == null ? null : targets.get(found.id());
    }

    /**
     * The body of one of the sequence's objects: the one playing a role, or the one the sequence spawned.
     *
     * @param binding the object's name, as the sequence's editor shows it
     * @return the body, or nothing for a role nobody plays, an object this side has no body of, or one whose body is
     *     gone
     * @implNote Unreal's {@code GetBoundObjects}, for the one object a binding has.
     */
    @Nullable
    @ScriptCallable(name = "getSequenceObjectEntity", pure = true)
    public Entity entity(String binding) {
        SequenceTarget target = target(binding);
        return target == null ? null : target.entity();
    }

    public Status status() {
        return status;
    }

    /**
     * Whether it is playing: not held, and not over.
     *
     * @return whether its time is going on
     */
    @ScriptCallable(name = "isSequencePlaying", pure = true)
    public boolean isPlaying() {
        return status == Status.PLAYING;
    }

    /**
     * Whether it is held where it is, to be resumed.
     *
     * @return whether it is paused
     */
    @ScriptCallable(name = "isSequencePaused", pure = true)
    public boolean isPaused() {
        return status == Status.PAUSED;
    }

    /**
     * Whether it is over: played to its end, or stopped. Nothing it held is held any more.
     *
     * @return whether it is over
     */
    @ScriptCallable(name = "isSequenceFinished", pure = true)
    public boolean isFinished() {
        return status == Status.FINISHED;
    }

    /**
     * Over by playing to its end rather than stopped: asked by a finishing track that cuts something short only on a
     * stop (a sound still ringing).
     */
    public boolean hasPlayedOut() {
        return playedOut;
    }

    /**
     * How far into the sequence it is.
     *
     * @return seconds from its start
     */
    @ScriptCallable(name = "getSequenceTime", pure = true)
    public float time() {
        return time;
    }

    /**
     * How long the sequence is.
     *
     * @return seconds from its start to its end
     */
    @ScriptCallable(name = "getSequenceDuration", pure = true)
    public float duration() {
        return sequence.duration();
    }

    /**
     * How fast it plays: 1 as it was made.
     *
     * @return its speed
     */
    @ScriptCallable(name = "getSequenceRate", pure = true)
    public float rate() {
        return rate;
    }

    /** Holds it where it is, and what it plays with it, until it is resumed. */
    @ScriptCallable(name = "pauseSequence", side = ScriptSide.AUTHORITY_ONLY)
    public void pause() {
        if (status == Status.PLAYING && authority()) {
            status = Status.PAUSED;
            pausedChanged();
            Sequences.changed(this);
        }
    }

    /** Lets a held sequence go on from where it is. */
    @ScriptCallable(name = "resumeSequence", side = ScriptSide.AUTHORITY_ONLY)
    public void resume() {
        if (status == Status.PAUSED && authority()) {
            status = Status.PLAYING;
            pausedChanged();
            Sequences.changed(this);
        }
    }

    /**
     * Goes to a moment of the sequence without playing what is in between: nothing it would have said on the way is
     * said. Held, it stays held there.
     *
     * @param seconds how far into the sequence to go
     */
    @ScriptCallable(name = "seekSequence", side = ScriptSide.AUTHORITY_ONLY)
    public void seek(float seconds) {
        // NaN (a script's 0 / 0) is nowhere to go
        if (status != Status.FINISHED && authority() && Float.isFinite(seconds)) {
            float to = Mth.clamp(seconds, 0f, sequence.duration());
            if (evaluating) {
                // asked by a listener mid-evaluation: deferred until that is through, so every track has been at the
                // same moment
                pendingSeek = to;
                return;
            }
            if (to <= 0f) {
                // back to the top: the first moment is played again
                evaluated = NOT_YET;
            }
            seeks++;
            sought(to);
            evaluate(to, false);
            Sequences.changed(this);
        }
    }

    /**
     * Changes how fast it plays, from now on.
     *
     * @param rate 1 as it was made, 0.5 at half speed; never backwards
     */
    @ScriptCallable(name = "setSequenceRate", side = ScriptSide.AUTHORITY_ONLY)
    public void setRate(@ScriptPin(defaultValue = "1") float rate) {
        // NaN would be a time that never reaches the end
        if (status != Status.FINISHED && authority() && Float.isFinite(rate)) {
            this.rate = Math.max(0f, rate);
            Sequences.changed(this);
        }
    }

    /**
     * Ends it where it is: what its tracks are to put back is put back, what it spawned is taken away, and the bodies
     * it held are their own again.
     */
    @ScriptCallable(name = "stopSequence", side = ScriptSide.AUTHORITY_ONLY)
    public void stop() {
        if (authority()) {
            end(false);
        }
    }

    /** A client's copy is steered by its server alone. */
    private boolean authority() {
        return !level.isClientSide();
    }

    public SequencePlayer onEvent(String name, Consumer<SequenceEvent> listener) {
        listeners.computeIfAbsent(name, key -> new ArrayList<>()).add(listener);
        return this;
    }

    public SequencePlayer onEvent(Consumer<SequenceEvent> listener) {
        everyEvent.add(listener);
        return this;
    }

    /** Told when it is over: true for a sequence played to its end, false for one stopped before it. */
    public SequencePlayer onFinished(Consumer<Boolean> listener) {
        finished.add(listener);
        return this;
    }

    public void stopHearing(Consumer<SequenceEvent> listener) {
        everyEvent.remove(listener);
        listeners.values().forEach(named -> named.remove(listener));
    }

    public void stopAwaiting(Consumer<Boolean> listener) {
        finished.remove(listener);
    }

    void fire(String name, @Nullable SequenceBinding binding, CompoundTag payload) {
        SequenceTarget target = binding == null ? null : targets.get(binding.id());
        SequenceEvent event = new SequenceEvent(this, name, binding, target, payload);
        for (Consumer<SequenceEvent> listener : List.copyOf(everyEvent)) {
            hear(listener, event);
        }
        List<Consumer<SequenceEvent>> named = listeners.get(name);
        if (named != null) {
            for (Consumer<SequenceEvent> listener : List.copyOf(named)) {
                hear(listener, event);
            }
        }
        // also to the target's own scripts, as a Custom Script Event of that name with the payload as its parameters
        Entity entity = target == null ? null : target.entity();
        if (entity != null) {
            for (ScriptComponent script : ESEntityRuntime.findAll(entity, ScriptComponent.class, new ArrayList<>())) {
                script.callCustomScriptEvent(name, arguments(script.customScriptEventParams(name), payload));
            }
        }
    }

    /**
     * The payload as the script event's arguments: each parameter the script's event declares takes the payload entry
     * of the same name, read as that parameter's kind (number, switch, text). A parameter with no entry, or of a kind a
     * payload cannot carry (a body, a vector), keeps its default.
     *
     * @implNote Unreal's event payload: variables bound to the endpoint's parameters by name.
     */
    static Map<String, Object> arguments(List<EventParams.Param> params, CompoundTag payload) {
        Map<String, Object> arguments = new HashMap<>();
        for (EventParams.Param param : params) {
            Tag entry = payload.get(param.name());
            Object kind = param.type().getDefaultValue();
            if (entry instanceof NumericTag number) {
                if (kind instanceof Float) {
                    arguments.put(param.name(), number.getAsFloat());
                } else if (kind instanceof Double) {
                    arguments.put(param.name(), number.getAsDouble());
                } else if (kind instanceof Integer) {
                    arguments.put(param.name(), number.getAsInt());
                } else if (kind instanceof Long) {
                    arguments.put(param.name(), number.getAsLong());
                } else if (kind instanceof Boolean) {
                    // any number but zero, whatever it was keyed as (256 as a byte is 0)
                    arguments.put(param.name(), number.getAsDouble() != 0);
                }
            } else if (entry instanceof StringTag text && kind instanceof String) {
                arguments.put(param.name(), text.getAsString());
            }
        }
        return arguments;
    }

    private void hear(Consumer<SequenceEvent> listener, SequenceEvent event) {
        try {
            listener.accept(event);
        } catch (RuntimeException e) {
            // the caller's code: a throw must not leave the sequence half evaluated
            EntityStudio.LOGGER.error("[es] a listener of sequence event '{}' threw", event.name(), e);
        }
    }

    void bind(UUID binding, SequenceTarget target) {
        targets.put(binding, target);
    }

    void addViewer(UUID player) {
        if (!viewers.contains(player)) {
            viewers.add(player);
        }
    }

    List<UUID> viewers() {
        return viewers;
    }

    public boolean wasToldForTests(UUID player) {
        return told.contains(player);
    }

    List<UUID> told() {
        return told;
    }

    Map<UUID, SequenceTarget> targets() {
        return targets;
    }

    /**
     * Fills the slots this side fills for itself, makes what plays each track here, and evaluates where it starts.
     *
     * @param startAt  seconds; above 0 for a client told of a playback already under way
     * @param nowTicks a client's tick count now ({@link #frame}); 0 on a server
     */
    void begin(float startAt, float startRate, boolean paused, double nowTicks) {
        this.rate = startRate;
        this.status = paused ? Status.PAUSED : Status.PLAYING;
        spawnOwn();
        // first, so last to finish: a body is the sequence's until every track has put back what it put
        for (SequenceBinding binding : sequence.bindings()) {
            SequenceHold hold = SequenceHold.start(new TrackContext(this, binding), protect.contains(binding.id()));
            if (hold != null) {
                runtimes.add(hold);
            }
        }
        List<SequenceBinding> ordered = followedFirst();
        Set<UUID> turnedLate = turnedLate(ordered);
        for (SequenceBinding binding : ordered) {
            if (!turnedLate.contains(binding.id())) {
                start(binding, false);
            }
        }
        // late tracks after every binding's others: a look-at reads where another binding has just been put,
        // whichever of the two the sequence lists first
        for (SequenceBinding binding : sequence.bindings()) {
            if (!turnedLate.contains(binding.id())) {
                start(binding, true);
            }
        }
        // and after those, what turns with a binding a look-at turns: that one faces where its look-at has left it,
        // not where its keys had it a moment before
        for (SequenceBinding binding : ordered) {
            if (turnedLate.contains(binding.id())) {
                start(binding, false);
                start(binding, true);
            }
        }
        TrackContext own = new TrackContext(this, null);
        for (SequenceTrack track : sequence.tracks()) {
            start(track, own);
        }
        syncedTime = startAt;
        syncedTick = nowTicks;
        if (paused) {
            pausedChanged();
        }
        // from the top it is played, so what is keyed at 0 happens; from anywhere else it is arrived at
        evaluate(startAt, startAt <= 0f && !paused);
    }

    /**
     * The bindings, each after whatever its attach track has it follow: a follower's transform is measured from where
     * the followed has just been put, this same tick. Two that follow each other at the same moment follow nothing
     * ({@link AttachTrack#followedAt}), so which of them comes first is no matter.
     */
    private List<SequenceBinding> followedFirst() {
        List<SequenceBinding> ordered = new ArrayList<>();
        Set<UUID> met = new HashSet<>();
        for (SequenceBinding binding : sequence.bindings()) {
            followedFirst(binding, met, ordered);
        }
        return ordered;
    }

    /**
     * Of {@code ordered}, the bindings that turn with one a late track turns, and whatever follows those in turn.
     *
     * @param ordered {@link #followedFirst}: what is followed is met before what follows it
     */
    private Set<UUID> turnedLate(List<SequenceBinding> ordered) {
        Set<UUID> late = new HashSet<>();
        for (SequenceBinding binding : ordered) {
            AttachTrack attach = AttachTrack.of(binding);
            if (attach == null) {
                continue;
            }
            for (AttachTrack.Section section : attach.sections()) {
                SequenceBinding followed = sequence.binding(section.target());
                if (followed != null
                        && !followed.id().equals(binding.id())
                        && (late.contains(followed.id()) || section.followRotation() && hasLate(followed))) {
                    late.add(binding.id());
                }
            }
        }
        return late;
    }

    private static boolean hasLate(SequenceBinding binding) {
        for (SequenceTrack track : binding.tracks()) {
            if (track.type().isLate()) {
                return true;
            }
        }
        return false;
    }

    /** Starts {@code binding}'s late tracks, or its others. */
    private void start(SequenceBinding binding, boolean late) {
        TrackContext context = new TrackContext(this, binding);
        for (SequenceTrack track : binding.tracks()) {
            if (track.type().isLate() == late) {
                start(track, context);
            }
        }
    }

    private void followedFirst(SequenceBinding binding, Set<UUID> met, List<SequenceBinding> ordered) {
        if (!met.add(binding.id())) {
            return;
        }
        AttachTrack attach = AttachTrack.of(binding);
        if (attach != null) {
            for (AttachTrack.Section section : attach.sections()) {
                SequenceBinding followed = sequence.binding(section.target());
                if (followed != null) {
                    followedFirst(followed, met, ordered);
                }
            }
        }
        ordered.add(binding);
    }

    private void start(SequenceTrack track, TrackContext context) {
        TrackRuntime runtime = track.type().start(track, context);
        if (runtime != null) {
            runtimes.add(runtime);
        }
    }

    private void spawnOwn() {
        boolean client = level.isClientSide();
        for (SequenceBinding binding : sequence.bindings()) {
            if (binding.kind() == SequenceBinding.Kind.ROLE || binding.isLocal() != client) {
                continue;
            }
            if (targets.containsKey(binding.id())) {
                // the caller handed in a body in place of the spawn
                continue;
            }
            Quaternionf rotation = new Quaternionf(origin.rotation());
            if (binding.kind().isBuiltIn()) {
                ESObject tree = binding.kind() == SequenceBinding.Kind.LIGHT
                        ? SequenceCamera.light(binding.settings())
                        : SequenceCamera.tree();
                PrefabInstance made = LocalPrefabs.spawn(level, tree, origin.position(), rotation, null);
                localSpawns.add(made);
                targets.put(binding.id(), SequenceTarget.ofLocal(made));
                continue;
            }
            ResourceLocation prefab = ResourceLocation.tryParse(binding.prefab());
            if (prefab == null) {
                continue;
            }
            if (client) {
                PrefabInstance local = LocalPrefabs.spawn(level, prefab, origin.position(), rotation, null);
                if (local != null) {
                    localSpawns.add(local);
                    targets.put(binding.id(), SequenceTarget.ofLocal(local));
                }
            } else if (level instanceof ServerLevel server) {
                StudioEntity body = StudioEntities.spawn(
                        server, prefab, origin.position(), rotation, StudioEntities.Options.DEFAULT, null);
                if (body != null) {
                    if (!binding.keep()) {
                        spawned.add(body);
                    }
                    targets.put(binding.id(), SequenceTarget.of(body));
                }
            }
        }
    }

    /** A server tick: on by a tick while playing; evaluated in place while paused or the level is frozen. */
    void tick(boolean levelRuns) {
        if (status == Status.FINISHED) {
            return;
        }
        if (status == Status.PAUSED || !levelRuns) {
            evaluate(time, false);
            return;
        }
        float next = time + rate / 20f;
        if (next >= sequence.duration()) {
            evaluate(sequence.duration(), true);
            // unless a listener of its last moment sent it elsewhere, or held it there
            if (status == Status.PLAYING && time >= sequence.duration()) {
                if (heldAtEnd) {
                    pause();
                } else {
                    end(true);
                }
            }
        } else {
            evaluate(next, true);
        }
    }

    /**
     * A client's frame.
     *
     * @param nowTicks ticks this client's level has run, plus the partial tick: a clock that stops with the game and
     *                 never steps back, unlike the level's own time, which the server corrects every second
     */
    void frame(double nowTicks) {
        if (status == Status.FINISHED) {
            return;
        }
        if (status == Status.PAUSED) {
            evaluate(time, false);
            return;
        }
        float now = Mth.clamp(syncedTime + (float) ((nowTicks - syncedTick) / 20.0) * rate, 0f, sequence.duration());
        evaluate(now, now >= evaluated);
    }

    /** Seconds of drift past which a client's playback is put where the server's is: Unreal's 200 ms. */
    private static final float RESYNC = 0.2f;

    int seeks() {
        return seeks;
    }

    /** For a client joining a playback already sought: the server's count. */
    void seeks(int known) {
        this.seeks = known;
    }

    private void sought(float to) {
        for (int i = 0; i < runtimes.size(); i++) {
            runtimes.get(i).sought(to);
        }
    }

    /**
     * A client told where its server's playback is.
     *
     * @param serverSeeks the server's count of its seeks: a different count from this client's means a seek, the same
     *                    a regular update or a pause
     */
    void sync(float serverTime, float serverRate, boolean paused, int serverSeeks, double nowTicks) {
        if (status == Status.FINISHED) {
            return;
        }
        boolean seek = serverSeeks != seeks;
        seeks = serverSeeks;
        if (seek) {
            if (serverTime <= 0f) {
                evaluated = NOT_YET;
            }
            sought(serverTime);
        }
        boolean wasPaused = status == Status.PAUSED;
        if (!seek && wasPaused == paused && !paused && serverRate == rate) {
            // a regular update: followed only past RESYNC of drift, so a playback in step is not jerked about by a
            // packet that took a little longer than the last
            float here = syncedTime + (float) ((nowTicks - syncedTick) / 20.0) * rate;
            if (Math.abs(here - serverTime) <= RESYNC) {
                return;
            }
        }
        rate = serverRate;
        status = paused ? Status.PAUSED : Status.PLAYING;
        syncedTime = serverTime;
        syncedTick = nowTicks;
        if (wasPaused != paused) {
            pausedChanged();
        }
        // told, not played: whatever is between here and there was the server's to say
        evaluate(serverTime, false);
    }

    private void evaluate(float to, boolean played) {
        float previous = played ? evaluated : to;
        // held at the top before anything was played (started paused or frozen): the first moment is still to come.
        // Once played, a pause there does not bring it back
        if (played || evaluated != NOT_YET || to > 0f) {
            evaluated = to;
        }
        time = to;
        evaluating = true;
        try {
            // by index, re-checking each round: a listener may stop the playback from inside a track
            for (int i = 0; i < runtimes.size() && status != Status.FINISHED; i++) {
                try {
                    runtimes.get(i).evaluate(to, previous, played);
                } catch (RuntimeException e) {
                    EntityStudio.LOGGER.error("[es] a track of sequence '{}' threw; the playback is stopped", ref, e);
                    end(false);
                    return;
                }
            }
        } finally {
            evaluating = false;
        }
        float wanted = pendingSeek;
        if (wanted >= 0f) {
            pendingSeek = -1f;
            seek(wanted);
        }
    }

    private void undo(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] sequence '{}' threw while ending", ref, e);
        }
    }

    private void pausedChanged() {
        for (TrackRuntime runtime : runtimes) {
            runtime.paused(status == Status.PAUSED);
        }
    }

    /** Over, on this side: a server's by playing out or being stopped, a client's by being told. */
    void end(boolean completed) {
        if (status == Status.FINISHED) {
            return;
        }
        status = Status.FINISHED;
        playedOut = completed;
        // reverse order: what was written last is put back first
        for (int i = runtimes.size() - 1; i >= 0; i--) {
            TrackRuntime runtime = runtimes.get(i);
            undo(runtime::finish);
        }
        runtimes.clear();
        // each step guarded: one that throws must not leave the rest undone, nor clients and listeners untold
        for (PrefabInstance local : localSpawns) {
            undo(() -> LocalPrefabs.destroy(local));
        }
        localSpawns.clear();
        for (Entity body : spawned) {
            undo(body::discard);
        }
        spawned.clear();
        undo(() -> Sequences.ended(this, completed));
        for (Consumer<Boolean> listener : List.copyOf(finished)) {
            try {
                listener.accept(completed);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a listener of sequence '{}' finishing threw", ref, e);
            }
        }
    }
}
