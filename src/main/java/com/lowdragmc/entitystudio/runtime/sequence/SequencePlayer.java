package com.lowdragmc.entitystudio.runtime.sequence;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.EventTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.LifetimeTrack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

    /** What this side made for its bindings, by id: taken away as they go, and at the end. */
    private final Map<UUID, SequenceHandover.Made> made = new LinkedHashMap<>();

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

    /** {@link #NEXT_FRAME} from when the server says it until this client's next frame. */
    private double syncedTick;

    /**
     * A packet comes in before its frame's ticks are run, when the tick count is short of the time that has passed by
     * all of them, so what it says is anchored, and compared, only once they are.
     */
    private static final double NEXT_FRAME = Double.NaN;

    /** What a regular update last said, until the next frame has compared it; NaN for nothing. */
    private float heard = Float.NaN;

    /** The tick count of the frame before; NaN for none yet. */
    private double lastFrame = Double.NaN;

    /** The last update was read after a long frame and not compared ({@link #STALL}). */
    private boolean passedOver;

    /** The bindings there only part of the time, by id ({@link LifetimeTrack}); the rest are there throughout. */
    private final Map<UUID, LifetimeTrack> lifetimes = new HashMap<>();

    /** Of those, the ones whose tracks play at the moment being evaluated. */
    private final Set<UUID> there = new HashSet<>();

    /**
     * Of those, the ones that have a body here: made at the start of the evaluation they come in, taken away at the end
     * of the one they go, after their tracks have put back what they put.
     */
    private final Set<UUID> present = new HashSet<>();

    /** An editor's preview ({@link SequencePlayback#previewed}): events change the level only when their keys say so. */
    private boolean previewed;

    /** What the playing this one takes the place of left to it; null for one that takes no other's. */
    @Nullable
    private SequenceHandover handover;

    /** What random ranges are picked by. */
    private int seed;

    /** While the director's tree is put into the level and its Begin Play runs ({@link #direct}). */
    private boolean directing;

    /** A stop asked for while {@link #directing}. */
    private boolean stopAsked;

    /** The director's tree ({@link Sequence#director}), standing at the origin on the server while this plays. */
    @Nullable
    private PrefabInstance director;

    /**
     * On the server: what hears a client's claim on an animation of an object ({@link SequencePayloads.Claim}), by the
     * object.
     */
    private final Map<UUID, List<Consumer<SequencePayloads.Claim>>> claimants = new HashMap<>();

    /** The playing each director's tree directs: what an unwired playback pin in its script means. */
    private static final Map<PrefabInstance, SequencePlayer> DIRECTING =
            new MapMaker().weakKeys().makeMap();

    SequencePlayer(int id, Sequence sequence, String ref, Level level, SequenceOrigin origin, boolean viewer) {
        this.id = id;
        this.seed = id;
        // a disabled binding is not in what is played, on either side
        this.sequence = sequence.played();
        this.ref = ref;
        this.level = level;
        this.origin = origin;
        this.viewer = viewer;
        for (SequenceBinding binding : this.sequence.bindings()) {
            LifetimeTrack lifetime = LifetimeTrack.of(binding);
            if (lifetime != null) {
                lifetimes.put(binding.id(), lifetime);
            }
        }
    }

    /** The same number on the server and on every client it was told to. */
    public int id() {
        return id;
    }

    /**
     * What a track picks its random ranges by: the same for everybody watching a playing, another for the next one.
     * An editor's preview shown again keeps its own, so that a change of the sequence does not change those too.
     */
    public int seed() {
        return seed;
    }

    /** Before {@link #begin}, on a client: the server's. */
    void seed(int known) {
        this.seed = known;
    }

    /** Before {@link #begin}: this takes the place of the playing that left {@code from}. */
    void takesOver(@Nullable SequenceHandover from) {
        handover = from;
        if (from != null) {
            seed = from.seed();
        }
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

    /**
     * Bindings measured from an origin of their own (doc 69 §34): given one by the playback, or by their transform track
     * where their body stood as this began. Told to clients with the rest of the start.
     */
    private final Map<UUID, SequenceOrigin> origins = new HashMap<>();

    /** What {@code binding}'s keys are measured from outside an attach section: its own origin, else the playback's. */
    public SequenceOrigin originOf(UUID binding) {
        SequenceOrigin own = origins.get(binding);
        return own != null ? own : origin;
    }

    /** The bindings with an origin of their own; for the start a client is sent. */
    Map<UUID, SequenceOrigin> origins() {
        return origins;
    }

    void origin(UUID binding, SequenceOrigin own) {
        origins.put(binding, own);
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

    void previewed(boolean previewed) {
        this.previewed = previewed;
    }

    void claimant(UUID binding, Consumer<SequencePayloads.Claim> claimant, boolean hears) {
        if (hears) {
            claimants.computeIfAbsent(binding, key -> new ArrayList<>()).add(claimant);
            return;
        }
        List<Consumer<SequencePayloads.Claim>> heard = claimants.get(binding);
        if (heard != null && heard.remove(claimant) && heard.isEmpty()) {
            claimants.remove(binding);
        }
    }

    /** Heard only from the player whose own body the object is: no client claims what it does not steer. */
    void claimed(ServerPlayer from, SequencePayloads.Claim claim) {
        SequenceTarget target = target(claim.binding());
        List<Consumer<SequencePayloads.Claim>> heard = claimants.get(claim.binding());
        if (target == null || target.entity() != from || heard == null || status == Status.FINISHED) {
            return;
        }
        for (Consumer<SequencePayloads.Claim> claimant : List.copyOf(heard)) {
            claimant.accept(claim);
        }
    }

    /** Whether this is an editor's preview, on both sides. */
    public boolean isPreview() {
        return previewed;
    }

    /**
     * The tree the sequence's director script runs on while this plays ({@link Sequence#director}); null on a client,
     * for a sequence with none, for an editor's preview, and once it is over.
     */
    @Nullable
    public PrefabInstance director() {
        return director;
    }

    /** The playing the tree of a running director script directs; null for any other tree. */
    @Nullable
    public static SequencePlayer directedBy(@Nullable PrefabInstance tree) {
        return tree == null ? null : DIRECTING.get(tree);
    }

    void protect(UUID binding) {
        protect.add(binding);
    }

    /** Whether {@code entity} fills a slot the sequence moves or animates: it does not go about its own business. */
    public boolean holds(Entity entity) {
        return fills(entity, false);
    }

    /**
     * Whether {@code entity} fills a slot the sequence puts somewhere ({@link SequenceHold#places}): such a body is not
     * predicted by its own player's client, nor walked or turned by its player.
     */
    public boolean places(Entity entity) {
        return fills(entity, true);
    }

    private boolean fills(Entity entity, boolean placed) {
        if (status == Status.FINISHED) {
            return false;
        }
        for (SequenceBinding binding : sequence.bindings()) {
            SequenceTarget target = target(binding.id());
            if (target != null
                    && target.local() == null
                    && target.entity() == entity
                    && isThere(binding.id())
                    && (placed ? SequenceHold.places(binding) : SequenceHold.controls(binding))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Who a slot stands for; null for one nobody filled, filled on the other side only, or not there at this moment
     * ({@link LifetimeTrack}).
     */
    @Nullable
    public SequenceTarget target(UUID binding) {
        return lifetimes.containsKey(binding) && !present.contains(binding) ? null : targets.get(binding);
    }

    @Nullable
    public SequenceTarget target(String binding) {
        SequenceBinding found = sequence.binding(binding);
        return found == null ? null : target(found.id());
    }

    /** Whether the binding's tracks play now: always, but for one with a lifetime track outside its sections. */
    public boolean isThere(UUID binding) {
        return !lifetimes.containsKey(binding) || there.contains(binding);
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
            tellPaused(true);
        }
    }

    /** Lets a held sequence go on from where it is. */
    @ScriptCallable(name = "resumeSequence", side = ScriptSide.AUTHORITY_ONLY)
    public void resume() {
        if (status == Status.PAUSED && authority()) {
            status = Status.PLAYING;
            pausedChanged();
            Sequences.changed(this);
            tellPaused(false);
        }
    }

    private void tellPaused(boolean paused) {
        MulticastDelegate<Boolean> told = pauseListeners;
        if (told != null) {
            told.broadcast(paused);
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
            if (evaluating || directing) {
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
        if (directing) {
            stopAsked = true;
        } else if (authority()) {
            end(false);
        }
    }

    /** A client's copy is steered by its server alone. */
    private boolean authority() {
        return !level.isClientSide();
    }

    /** Hears every event of that name it says, from now on. */
    public Subscription onEvent(String name, Consumer<SequenceEvent> listener) {
        return added(listeners.computeIfAbsent(name, key -> new ArrayList<>()), listener);
    }

    /** Hears every event it says, from now on. */
    public Subscription onEvent(Consumer<SequenceEvent> listener) {
        return added(everyEvent, listener);
    }

    /** Told when it is over: true for a sequence played to its end, false for one stopped before it. */
    public Subscription onFinished(Consumer<Boolean> listener) {
        return added(finished, listener);
    }

    /**
     * Told when the server holds it (true) or lets it go on (false) — {@link #pause()}, {@link #resume()}; not when it
     * starts held, which {@link #isPaused()} answers.
     *
     * @implNote Unreal's {@code OnPause}; its {@code OnPlay} for a resume is the listener's, told false.
     */
    public Subscription onPaused(Consumer<Boolean> listener) {
        MulticastDelegate<Boolean> made = pauseListeners;
        if (made == null) {
            pauseListeners = made = new MulticastDelegate<>();
        }
        return made.add(listener);
    }

    @Nullable
    private MulticastDelegate<Boolean> pauseListeners;

    private static <T> Subscription added(List<T> to, T listener) {
        to.add(listener);
        return Subscription.once(() -> to.remove(listener));
    }

    /** Takes off a listener {@link SequencePlayback#start(Consumer, Consumer)} put on for one start. */
    void stopHearing(Consumer<SequenceEvent> listener) {
        everyEvent.remove(listener);
        listeners.values().forEach(named -> named.remove(listener));
    }

    void stopAwaiting(Consumer<Boolean> listener) {
        finished.remove(listener);
    }

    void fire(String name, @Nullable SequenceBinding binding, CompoundTag payload, Map<String, UUID> objects) {
        SequenceTarget target = binding == null ? null : target(binding.id());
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
        // also to the target's own scripts, and to the director, as a Custom Script Event of that name with the payload
        // as its parameters
        Entity entity = target == null ? null : target.entity();
        if (entity != null) {
            for (ScriptComponent script : ESEntityRuntime.findAll(entity, ScriptComponent.class, new ArrayList<>())) {
                script.callCustomScriptEvent(
                        name, arguments(script.customScriptEventParams(name), payload, objects, binding));
            }
        }
        PrefabInstance directing = director;
        if (directing != null && !directing.isDestroyed()) {
            for (ESComponent component : directing.root().components()) {
                if (component instanceof ScriptComponent script) {
                    script.callCustomScriptEvent(
                            name, arguments(script.customScriptEventParams(name), payload, objects, binding));
                }
            }
        }
    }

    /**
     * The event as the script event's arguments. A body or prefab parameter takes one of the sequence's objects — its
     * body, or the prefab it is (the tree a spawned object or a camera is, the body's own prefab for a role): the object
     * the key names for it, else the object of the parameter's own name, else the object the event is under. Every
     * other parameter takes the payload entry of its name, read as that parameter's type. A parameter nothing fills
     * keeps its default.
     *
     * @param objects the objects the key names, by parameter ({@link EventTrack.Key#objects})
     * @param own     the object the event is under; null for an event of the sequence itself
     * @implNote Unreal's event payload: variables bound to the endpoint's parameters by name; an object binding id
     *     parameter picked from the sequence's bindings ({@code FMovieSceneObjectBindingID}); and the bound object pin,
     *     the parameter that takes the object of the binding the event track is on.
     */
    Map<String, Object> arguments(
            List<EventParams.Param> params,
            CompoundTag payload,
            Map<String, UUID> objects,
            @Nullable SequenceBinding own) {
        Map<String, Object> arguments = new HashMap<>();
        for (EventParams.Param param : params) {
            Class<?> type = param.type().resolve() instanceof Class<?> resolved ? resolved : null;
            boolean body = type != null && Entity.class.isAssignableFrom(type);
            if (body || type != null && ESObject.class.isAssignableFrom(type)) {
                SequenceTarget given = argumentTarget(param.name(), objects, own);
                Object value = given == null ? null : body ? given.entity() : prefabOf(given);
                if (value != null && type.isInstance(value)) {
                    arguments.put(param.name(), value);
                }
                continue;
            }
            Tag entry = payload.get(param.name());
            Object kind = param.type().getDefaultValue();
            boolean plain = kind instanceof Number || kind instanceof Boolean || kind instanceof String;
            if (entry != null && !plain) {
                // a vector, a tag, an enum, an item…: as a graph saves a constant of that type, which for many of them
                // is text or a number too
                Object value = EventParams.decode(param.type(), entry);
                if (value != null) {
                    arguments.put(param.name(), value);
                }
            } else if (entry instanceof NumericTag number) {
                if (kind instanceof Float) {
                    arguments.put(param.name(), number.getAsFloat());
                } else if (kind instanceof Double) {
                    arguments.put(param.name(), number.getAsDouble());
                } else if (kind instanceof Integer) {
                    arguments.put(param.name(), number.getAsInt());
                } else if (kind instanceof Long) {
                    arguments.put(param.name(), number.getAsLong());
                } else if (kind instanceof Short) {
                    arguments.put(param.name(), number.getAsShort());
                } else if (kind instanceof Byte) {
                    arguments.put(param.name(), number.getAsByte());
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

    /** Which of the sequence's objects a body or prefab parameter takes — see {@link #arguments}. */
    @Nullable
    private SequenceTarget argumentTarget(String param, Map<String, UUID> objects, @Nullable SequenceBinding own) {
        UUID chosen = objects.get(param);
        if (chosen != null) {
            return EventTrack.NOBODY.equals(chosen) ? null : target(chosen);
        }
        SequenceBinding named = sequence.binding(param);
        // not one each client makes for itself, on a server, which has none of them: the editor offers those to no
        // director's parameter either, and shows the key's own object for one named so
        if (named != null && (isClient() || !named.isLocal())) {
            return target(named.id());
        }
        return own == null ? null : target(own.id());
    }

    /** The prefab an object is here: its own tree, or the tree its body wears — the steering one first. */
    @Nullable
    private static ESObject prefabOf(SequenceTarget target) {
        PrefabInstance local = target.local();
        if (local != null) {
            return local.isDestroyed() ? null : local.root();
        }
        Entity entity = target.entity();
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        return runtime == null ? null : runtime.findIn(PrefabInstance::root);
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

    /** A client told its server made a body for a slot while playing ({@link LifetimeTrack}), or took it away. */
    void rebind(UUID binding, @Nullable SequenceTarget target) {
        if (target == null) {
            targets.remove(binding);
        } else {
            targets.put(binding, target);
        }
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

    /** The bodies it plays on now, on this side; none for a camera or light, or a slot nobody fills. */
    public List<Entity> bodies() {
        List<Entity> bodies = new ArrayList<>(targets.size());
        for (SequenceTarget target : targets.values()) {
            Entity body = target.entity();
            if (body != null) {
                bodies.add(body);
            }
        }
        return bodies;
    }

    /** Whether {@code entity} is one of the bodies this plays on, or rides with one (or carries one). */
    public boolean playsOn(Entity entity) {
        Entity root = entity.getRootVehicle();
        for (SequenceTarget target : targets.values()) {
            Entity body = target.entity();
            if (body != null && body.getRootVehicle() == root) {
                return true;
            }
        }
        return false;
    }

    /**
     * Fills the slots this side fills for itself, makes what plays each track here, and evaluates where it starts.
     *
     * @param startAt seconds; above 0 for a client told of a playback already under way
     */
    void begin(float startAt, float startRate, boolean paused) {
        this.rate = startRate;
        this.status = paused ? Status.PAUSED : Status.PLAYING;
        if (handover != null && startAt <= 0f && !paused) {
            // played from its top, as a game plays it: what it makes begins its play then too
            handover.takeAwayMade();
        }
        spawnOwn();
        // before anything is evaluated, so its Begin Play has run when the first events call it
        direct();
        if (status == Status.FINISHED) {
            // stopped as it began (a spawned body's script, the director's Begin Play): nothing is to be started
            return;
        }
        targets.values().forEach(SequencePlayer::makeReady);
        // first, so last to finish: a body is the sequence's until every track has put back what it put
        for (SequenceBinding binding : sequence.bindings()) {
            TrackContext context = new TrackContext(this, binding);
            boolean protectedOne = protect.contains(binding.id());
            if (lifetimes.containsKey(binding.id())) {
                runtimes.add(new Gate(binding.id(), () -> SequenceHold.start(context, protectedOne)));
            } else {
                SequenceHold hold = SequenceHold.start(context, protectedOne);
                if (hold != null) {
                    runtimes.add(hold);
                }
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
        syncedTick = NEXT_FRAME;
        // as it is now: the director's Begin Play may have paused it
        boolean held = status == Status.PAUSED;
        if (held) {
            pausedChanged();
        }
        // from the top it is played, so what is keyed at 0 happens; from anywhere else it is arrived at. A seek the
        // director's Begin Play asked for follows this ({@link #seek} while directing)
        evaluate(startAt, startAt <= 0f && !held);
    }

    /** A body that has not ticked yet has its trees built now: the hold and the tracks look for them as they start. */
    private static void makeReady(SequenceTarget target) {
        Entity body = target.entity();
        if (body != null) {
            ESLevelRuntime.standByNow(body);
        }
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
        SequenceBinding binding = context.binding();
        if (binding != null && lifetimes.containsKey(binding.id())) {
            if (!(track instanceof LifetimeTrack)) {
                runtimes.add(new Gate(binding.id(), () -> track.type().start(track, context)));
            }
            return;
        }
        TrackRuntime runtime = track.type().start(track, context);
        if (runtime != null) {
            runtimes.add(runtime);
        }
    }

    /**
     * Puts the sequence's director script into the level, on the server: a tree of one object carrying it, standing at
     * the origin. Known as this playing's before its Begin Play runs, so a playback node in it that is wired to nothing
     * steers this playing from the first.
     */
    private void direct() {
        String script = sequence.director();
        if (script.isEmpty() || level.isClientSide() || status == Status.FINISHED) {
            return;
        }
        ESObject root = new ESObject("Director");
        ScriptComponent component = new ScriptComponent();
        component.setScriptRef(script);
        root.addComponent(component);
        // A seek or a stop its Begin Play asks for waits until that is over: a seek for the first evaluation (nothing
        // is there yet to be put anywhere), a stop for the tree to be done beginning before it is taken down
        directing = true;
        try {
            LocalPrefabs.spawn(level, root, origin.position(), origin.treeRotation(), tree -> {
                director = tree;
                DIRECTING.put(tree, this);
            });
        } finally {
            directing = false;
        }
        if (stopAsked) {
            stopAsked = false;
            end(false);
        }
    }

    /** Makes what this side makes of the bindings there throughout; the others are made as they come in. */
    private void spawnOwn() {
        for (SequenceBinding binding : sequence.bindings()) {
            // a spawned body's script may have stopped it: nothing more is made for what is over
            if (status == Status.FINISHED) {
                return;
            }
            if (!lifetimes.containsKey(binding.id())) {
                make(binding);
            }
        }
    }

    /**
     * Makes what this side makes of {@code binding} — on a server what everybody sees, on a client what only it has —
     * and fills its slot with it.
     *
     * @return false when there is nothing for this side to make: a role, the other side's, a body the caller handed in
     *     in its place, a prefab that is not there
     */
    private boolean make(SequenceBinding binding) {
        boolean client = level.isClientSide();
        if (binding.kind() == SequenceBinding.Kind.ROLE || binding.isLocal() != client) {
            return false;
        }
        if (targets.containsKey(binding.id())) {
            // the caller handed in a body in place of the spawn
            return false;
        }
        SequenceHandover.Made left = handover == null ? null : handover.take(binding, origin);
        if (left != null) {
            filled(left);
            return true;
        }
        Quaternionf rotation = origin.treeRotation();
        PrefabInstance local = null;
        if (binding.kind().isBuiltIn()) {
            ESObject tree = binding.kind() == SequenceBinding.Kind.LIGHT
                    ? SequenceCamera.light(binding.settings())
                    : SequenceCamera.tree();
            local = LocalPrefabs.spawn(level, tree, origin.position(), rotation, null);
        } else {
            ResourceLocation prefab = ResourceLocation.tryParse(binding.prefab());
            if (prefab == null) {
                return false;
            }
            if (client) {
                local = LocalPrefabs.spawn(level, prefab, origin.position(), rotation, null);
            } else if (level instanceof ServerLevel server) {
                // in its slot before its Begin Play: a script there that stops the playback, or throws, takes it away
                // with the rest
                StudioEntity body = StudioEntities.spawn(
                        server, prefab, origin.position(), rotation, StudioEntities.Options.DEFAULT, tree -> {
                            Entity host = tree.host();
                            if (host != null) {
                                filled(SequenceHandover.Made.of(binding, SequenceTarget.of(host)));
                            }
                        });
                return body != null && status != Status.FINISHED;
            }
        }
        if (local == null) {
            return false;
        }
        filled(SequenceHandover.Made.of(binding, SequenceTarget.ofLocal(local)));
        return true;
    }

    private void filled(SequenceHandover.Made by) {
        made.put(by.binding().id(), by);
        targets.put(by.binding().id(), by.target());
    }

    /**
     * Before an evaluation: the bindings with a lifetime track that are there at {@code time} and were not are made, the
     * ones that were and are not are marked to go. What goes is taken away after the evaluation ({@link #leave}), so
     * its tracks first put back what they put on it.
     */
    private void arrive(float time) {
        if (lifetimes.isEmpty()) {
            return;
        }
        float at = sequence.within(time);
        for (SequenceBinding binding : sequence.bindings()) {
            LifetimeTrack lifetime = lifetimes.get(binding.id());
            if (lifetime == null) {
                continue;
            }
            if (lifetime.isThereAt(at) && !awaited(binding)) {
                if (there.add(binding.id())) {
                    present.add(binding.id());
                    boolean came;
                    try {
                        came = make(binding);
                    } catch (RuntimeException e) {
                        // a body made while playing (its prefab's scripts begin as it is made): what threw as the
                        // playback began would have stopped it, and so does this
                        EntityStudio.LOGGER.error(
                                "[es] sequence '{}' threw making '{}'; the playback is stopped",
                                ref,
                                binding.name(),
                                e);
                        end(false);
                        return;
                    }
                    if (came) {
                        rebound(binding.id());
                    }
                    if (status == Status.FINISHED) {
                        return; // its scripts stopped the playback
                    }
                }
            } else {
                there.remove(binding.id());
            }
        }
    }

    /**
     * On a client, a body the server makes that it has not been told of yet: the binding comes in when it is, so that
     * its tracks start with a body to play on rather than without one for the whole stretch. A client's clock runs
     * ahead of the server's tick and of the packet saying which body it made.
     */
    private boolean awaited(SequenceBinding binding) {
        return level.isClientSide()
                && binding.kind() == SequenceBinding.Kind.SPAWN
                && !binding.isLocal()
                && !targets.containsKey(binding.id());
    }

    /**
     * After an evaluation: what has gone ({@link #arrive}) has its tracks finished, the last started first as at the
     * end (a body is the sequence's until they have put back what they put), and is taken away.
     */
    private void leave() {
        if (lifetimes.isEmpty()) {
            return;
        }
        for (UUID binding : List.copyOf(present)) {
            if (status == Status.FINISHED) {
                return; // a finish's script stopped the playback, which took everything away
            }
            if (!there.contains(binding)) {
                for (int i = runtimes.size() - 1; i >= 0 && i < runtimes.size(); i--) {
                    if (runtimes.get(i) instanceof Gate gate && gate.binding.equals(binding)) {
                        undo(gate::finish);
                    }
                }
                present.remove(binding);
                SequenceHandover.Made gone = made.remove(binding);
                if (gone != null) {
                    targets.remove(binding);
                    undo(gone::takeAway);
                    rebound(binding);
                }
            }
        }
    }

    /** A body the server made or took away while playing, for the clients that were told of the playback. */
    private void rebound(UUID binding) {
        if (!level.isClientSide()) {
            Sequences.rebound(this, binding);
        }
    }

    /**
     * One of a binding's tracks, played only while the binding is there ({@link LifetimeTrack}): started as it comes in,
     * finished as it goes — what it put is put back as at the end — and started anew when it comes back.
     */
    private final class Gate implements TrackRuntime {

        private final UUID binding;
        private final Supplier<TrackRuntime> starter;

        private boolean started;

        @Nullable
        private TrackRuntime played;

        Gate(UUID binding, Supplier<TrackRuntime> starter) {
            this.binding = binding;
            this.starter = starter;
        }

        @Override
        public void evaluate(float time, float previous, boolean played) {
            if (!there.contains(binding)) {
                return; // finished by leave, in the order the end finishes in
            }
            if (!started) {
                started = true;
                this.played = starter.get();
                if (this.played == null) {
                    return;
                }
                if (status == Status.PAUSED) {
                    this.played.paused(true);
                }
                if (played) {
                    // Come in by playing: what it begins once (an event, a sound) begins from where it came in, at that
                    // moment too, and nothing before it. Come in any other way (a seek), its first evaluation is not
                    // played, and arrived at as any seek is.
                    float in = Math.nextDown(lifetimes.get(binding).cameAt(sequence.within(time)));
                    this.played.cameIn(in);
                    previous = in;
                }
            }
            if (this.played != null) {
                this.played.evaluate(time, previous, played);
            }
        }

        @Override
        public void sought(float time) {
            if (played != null) {
                played.sought(time);
            }
        }

        @Override
        public void paused(boolean paused) {
            if (played != null) {
                played.paused(paused);
            }
        }

        @Override
        public void finish() {
            TrackRuntime was = played;
            started = false;
            played = null;
            if (was != null) {
                was.finish();
            }
        }

        @Override
        public void giveWay(Consumer<Runnable> afterwards) {
            if (played != null) {
                played.giveWay(afterwards);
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
        boolean stalled = nowTicks - lastFrame > STALL;
        lastFrame = nowTicks;
        float said = heard;
        heard = Float.NaN;
        if (status == Status.FINISHED) {
            return;
        }
        if (status == Status.PAUSED) {
            evaluate(time, false);
            return;
        }
        if (Double.isNaN(syncedTick)) {
            syncedTick = nowTicks;
        }
        float now = Mth.clamp(syncedTime + (float) ((nowTicks - syncedTick) / 20.0) * rate, 0f, sequence.duration());
        if (!Float.isNaN(said)) {
            passedOver = stalled && !passedOver;
            if (!passedOver && Math.abs(now - said) > RESYNC) {
                syncedTime = said;
                syncedTick = nowTicks;
                // told, not played: whatever is between here and there was the server's to say
                evaluate(said, false);
                return;
            }
        }
        evaluate(now, now >= evaluated);
    }

    /** Seconds of drift past which a client's playback is put where the server's is: Unreal's 200 ms. */
    private static final float RESYNC = 0.2f;

    /**
     * Ticks between two frames past which an update read in the second is not compared: it may have waited out the
     * whole of the long frame, and says where the server was then. The next one, a second later, is, long frame or
     * not: a client whose every frame is long is still put right.
     */
    private static final double STALL = 2.0;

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
    void sync(float serverTime, float serverRate, boolean paused, int serverSeeks) {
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
            heard = serverTime;
            return;
        }
        heard = Float.NaN;
        rate = serverRate;
        status = paused ? Status.PAUSED : Status.PLAYING;
        syncedTime = serverTime;
        syncedTick = NEXT_FRAME;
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
            arrive(to);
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
            if (status != Status.FINISHED) {
                leave();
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
        finish(completed, TrackRuntime::finish);
        // each step guarded: one that throws must not leave the rest undone, nor clients and listeners untold
        for (SequenceHandover.Made each : List.copyOf(made.values())) {
            // an editor's preview leaves nothing in its level; a client's own tree nobody else would take away
            if (previewed || !each.binding().keep() || each.target().local() != null) {
                undo(each::takeAway);
            }
        }
        made.clear();
        undo(() -> Sequences.ended(this, completed));
        tellFinished(completed);
    }

    /**
     * Over, for another playing to take its place at once: as {@link #end}, but what the other may take over is left
     * to it, and goes when that is {@linkplain SequenceHandover#close closed}. Its clients are not told: they hear of
     * it with the other's start, and of its end only where that does not reach them.
     *
     * @return null for one that is over already
     */
    @Nullable
    SequenceHandover giveWay() {
        if (status == Status.FINISHED) {
            return null;
        }
        SequenceHandover left = new SequenceHandover(this, made);
        made.clear();
        finish(false, runtime -> runtime.giveWay(left::afterwards));
        Sequences.gone(this);
        left.afterwards(() -> Sequences.tellEnded(this, false));
        tellFinished(false);
        return left;
    }

    private void finish(boolean completed, Consumer<TrackRuntime> last) {
        status = Status.FINISHED;
        playedOut = completed;
        // reverse order: what was written last is put back first
        for (int i = runtimes.size() - 1; i >= 0; i--) {
            TrackRuntime runtime = runtimes.get(i);
            undo(() -> last.accept(runtime));
        }
        runtimes.clear();
        // its End Play while what the sequence made is still there to be asked about
        PrefabInstance directing = director;
        if (directing != null) {
            director = null;
            undo(() -> LocalPrefabs.destroy(directing));
            DIRECTING.remove(directing);
        }
        there.clear();
        present.clear();
    }

    private void tellFinished(boolean completed) {
        for (Consumer<Boolean> listener : List.copyOf(finished)) {
            try {
                listener.accept(completed);
            } catch (RuntimeException e) {
                EntityStudio.LOGGER.error("[es] a listener of sequence '{}' finishing threw", ref, e);
            }
        }
    }
}
