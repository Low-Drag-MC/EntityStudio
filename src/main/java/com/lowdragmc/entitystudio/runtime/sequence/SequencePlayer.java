package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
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
 * @implNote Unreal's {@code UMovieSceneSequencePlayer} with a replicated {@code ALevelSequenceActor}: the server's time
 *     is sent, never the result, and each machine evaluates every track that is its to evaluate.
 */
public final class SequencePlayer {

    public enum Status {
        PLAYING,
        PAUSED,
        /** Over: played to its end or stopped. Nothing it held is held any more. */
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
    private float time;
    private float rate = 1f;
    private float evaluated = NOT_YET;
    private float approach;
    private final java.util.Set<UUID> protect = new java.util.HashSet<>();

    /** In the middle of evaluating its tracks, and where a listener asked to go from inside one; below 0 for nowhere. */
    private boolean evaluating;

    private float pendingSeek = -1f;

    /** Seeks so far: sent with where the playback is, which is how a client tells a seek from being put in step. */
    private int seeks;

    /** Who was told this playback began, so the same players are told what becomes of it wherever they have gone. */
    private final List<UUID> told = new ArrayList<>();

    /** A client's clock: where the server said the sequence was, and this client's tick count when it said so. */
    private float syncedTime;

    private double syncedTick;

    SequencePlayer(int id, Sequence sequence, String ref, Level level, SequenceOrigin origin, boolean viewer) {
        this.id = id;
        this.sequence = sequence;
        this.ref = ref;
        this.level = level;
        this.origin = origin;
        this.viewer = viewer;
    }

    // ---- what it is ----

    /** What the two sides name it by: the same number on the server and on every client it was told to. */
    public int id() {
        return id;
    }

    public Sequence sequence() {
        return sequence;
    }

    /** What the sequence is named in the library, or empty for one played without a name. */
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

    /**
     * Seconds over which a body is brought from where it stood to where its transform track has it, at the start:
     * 0 puts it there at once.
     */
    public float approach() {
        return approach;
    }

    void approach(float seconds) {
        this.approach = Math.max(0f, seconds);
    }

    void protect(UUID binding) {
        protect.add(binding);
    }

    /**
     * Whether the sequence has {@code entity}'s body for the while: it fills a slot the sequence moves or animates.
     * Such a body does not move itself; on its own player's client it is not predicted either.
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

    /** The entity a slot stands for, or null. */
    @Nullable
    public Entity entity(String binding) {
        SequenceTarget target = target(binding);
        return target == null ? null : target.entity();
    }

    // ---- where it is ----

    public Status status() {
        return status;
    }

    public boolean isPlaying() {
        return status == Status.PLAYING;
    }

    public boolean isFinished() {
        return status == Status.FINISHED;
    }

    /** Seconds into the sequence. */
    public float time() {
        return time;
    }

    public float rate() {
        return rate;
    }

    // ---- steering it: the server's, which its clients follow ----

    public void pause() {
        if (status == Status.PLAYING && authority()) {
            status = Status.PAUSED;
            pausedChanged();
            Sequences.changed(this);
        }
    }

    public void resume() {
        if (status == Status.PAUSED && authority()) {
            status = Status.PLAYING;
            pausedChanged();
            Sequences.changed(this);
        }
    }

    /** Goes to {@code seconds} without playing what is in between: no event there is said. */
    public void seek(float seconds) {
        if (status != Status.FINISHED && authority()) {
            float to = Mth.clamp(seconds, 0f, sequence.duration());
            if (evaluating) {
                // asked for by a listener in the middle of an evaluation: gone to once that one is through, so
                // every track has been at the same moment
                pendingSeek = to;
                return;
            }
            if (to <= 0f) {
                // sent back to the top: its first moment is to be played again
                evaluated = NOT_YET;
            }
            seeks++;
            sought(to);
            evaluate(to, false);
            Sequences.changed(this);
        }
    }

    /** How fast it plays: 1 as authored, 0.5 at half speed. Never backwards. */
    public void setRate(float rate) {
        if (status != Status.FINISHED && authority()) {
            this.rate = Math.max(0f, rate);
            Sequences.changed(this);
        }
    }

    /** Ends it where it is: what its tracks put back is put back, what it spawned is taken away. */
    public void stop() {
        if (authority()) {
            end(false);
        }
    }

    /** A client's copy is steered by its server alone. */
    private boolean authority() {
        return !level.isClientSide();
    }

    // ---- listening to it ----

    /** Hears {@code name} said by the sequence's event tracks. */
    public SequencePlayer onEvent(String name, Consumer<SequenceEvent> listener) {
        listeners.computeIfAbsent(name, key -> new ArrayList<>()).add(listener);
        return this;
    }

    /** Hears everything its event tracks say. */
    public SequencePlayer onEvent(Consumer<SequenceEvent> listener) {
        everyEvent.add(listener);
        return this;
    }

    /** Told when it is over: true for a sequence played to its end, false for one stopped before it. */
    public SequencePlayer onFinished(Consumer<Boolean> listener) {
        finished.add(listener);
        return this;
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
        // and the target's own scripts, as a Custom Script Event of that name
        Entity entity = target == null ? null : target.entity();
        if (entity != null) {
            for (ScriptComponent script : ESEntityRuntime.findAll(entity, ScriptComponent.class, new ArrayList<>())) {
                script.callCustomScriptEvent(name, (Map<String, Object>) null);
            }
        }
    }

    private void hear(Consumer<SequenceEvent> listener, SequenceEvent event) {
        try {
            listener.accept(event);
        } catch (RuntimeException e) {
            // a listener is the caller's code: what it throws must not leave the sequence half evaluated
            EntityStudio.LOGGER.error("[es] a listener of sequence event '{}' threw", event.name(), e);
        }
    }

    // ---- the playback itself ----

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
     * @param paused   whether it starts held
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
        for (SequenceBinding binding : sequence.bindings()) {
            TrackContext context = new TrackContext(this, binding);
            for (SequenceTrack track : binding.tracks()) {
                if (!track.type().isLate()) {
                    start(track, context);
                }
            }
        }
        // then the ones that read what those write, after every binding's: a look-at reads where another binding
        // has just been put, whichever of the two the sequence lists first
        for (SequenceBinding binding : sequence.bindings()) {
            TrackContext context = new TrackContext(this, binding);
            for (SequenceTrack track : binding.tracks()) {
                if (track.type().isLate()) {
                    start(track, context);
                }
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
                // handed in by whoever plays it, in place of what would be spawned
                continue;
            }
            Quaternionf rotation = new Quaternionf(origin.rotation());
            if (binding.kind().isBuiltIn()) {
                ESObject tree =
                        binding.kind() == SequenceBinding.Kind.LIGHT ? SequenceCamera.light() : SequenceCamera.tree();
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

    /** A server's tick: on by a tick's worth while it plays, held where it is while it does not. */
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
            end(true);
        } else {
            evaluate(next, true);
        }
    }

    /**
     * A client's frame.
     *
     * @param nowTicks this client's count of the ticks its level has run, and how far into the next one the frame
     *                 is: a clock that stops with the game and never steps back, unlike the level's own time, which
     *                 the server corrects every second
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

    /** Further than this from its server, a client's playback is put where the server's is: Unreal's 200 ms. */
    private static final float RESYNC = 0.2f;

    /** How many times it has been sent somewhere by a seek. */
    int seeks() {
        return seeks;
    }

    /** A client joining a playback that has been sought already: where its server's count stands. */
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
     * @param serverSeeks the server's count of its seeks: one more than this client knew of is a seek, and the same a
     *                    regular word or a pause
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
            // the server's regular word of where it is: followed only when this client has drifted, so a playback in
            // step is not jerked about by a packet that took a little longer than the last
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
        // held at the top before anything of it was played (started paused, or frozen): its first moment is still to
        // come. Once played, a pause there does not bring it back
        if (played || evaluated != NOT_YET || to > 0f) {
            evaluated = to;
        }
        time = to;
        evaluating = true;
        try {
            // by index, and looked at again each time round: a listener may stop the playback from inside a track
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
        // in the reverse of the order they began, as what was written last is put back first
        for (int i = runtimes.size() - 1; i >= 0; i--) {
            try {
                runtimes.get(i).finish();
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a track of sequence '{}' threw while finishing", ref, e);
            }
        }
        runtimes.clear();
        for (PrefabInstance local : localSpawns) {
            LocalPrefabs.destroy(local);
        }
        localSpawns.clear();
        for (Entity body : spawned) {
            body.discard();
        }
        spawned.clear();
        Sequences.ended(this, completed);
        for (Consumer<Boolean> listener : List.copyOf(finished)) {
            try {
                listener.accept(completed);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a listener of sequence '{}' finishing threw", ref, e);
            }
        }
    }
}
