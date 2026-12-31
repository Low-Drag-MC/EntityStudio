package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;

/**
 * A playing of a sequence being set up ({@link Sequences#play}): who fills its slots, where it is laid out from, who
 * looks through its cameras, who listens. Nothing happens until {@link #start}.
 *
 * <p>Listeners are given here rather than to the player it returns, so that what the sequence says at its very first
 * moment is heard.
 *
 * <p>To a script it is a handle passed from node to node: made by Create Sequence Playback, told who and where by the
 * nodes below — each hands the same playback on — and begun by Play Sequence. The server's alone: a client makes none,
 * and every node given none does nothing.
 *
 * @implNote Unreal's {@code ALevelSequenceActor} from {@code CreateLevelSequencePlayer}, before {@code Play}: where
 *     the bindings ({@code SetBindingByTag}) and transform origin ({@code DefaultInstanceData}) are set; a slot's name
 *     is Unreal's binding tag. Unlike Unreal, one body per slot, and nothing can change once begun where Unreal reads
 *     it again every evaluation (doc 69 §17.4).
 */
@ScriptClass(category = "es_sequence")
public final class SequencePlayback {

    final ServerLevel level;

    @Nullable
    private final Sequence sequence;

    final String ref;
    final Map<String, Entity> bound = new LinkedHashMap<>();
    final List<ServerPlayer> viewers = new ArrayList<>();
    final Map<String, List<Consumer<SequenceEvent>>> events = new LinkedHashMap<>();
    final List<Consumer<SequenceEvent>> everyEvent = new ArrayList<>();
    final List<Consumer<Boolean>> finished = new ArrayList<>();
    SequenceOrigin origin = SequenceOrigin.LEVEL;
    float rate = 1f;
    boolean paused;
    boolean heldAtEnd;
    boolean previewed;
    float approach;
    float startAt;
    final List<String> protect = new ArrayList<>();

    SequencePlayback(ServerLevel level, @Nullable Sequence sequence, String ref) {
        this.level = level;
        this.sequence = sequence;
        this.ref = ref;
    }

    /**
     * Has a body in the world play one of the sequence's roles: for as long as the sequence plays, what the role's
     * tracks say happens to that body. A role given two bodies is played by the last; one given none does nothing,
     * and neither does a name the sequence has no role of.
     *
     * @param binding the role's name, as the sequence's editor shows it
     * @param entity  the body that plays it
     * @return the same playback
     * @implNote Unreal's {@code SetBindingByTag}, for one actor.
     */
    @ScriptCallable(
            name = "bindSequenceRole",
            keywords = {"bind", "slot", "role", "actor", "binding", "cast"})
    public SequencePlayback bind(String binding, @Nullable Entity entity) {
        if (entity != null && binding != null && !binding.isEmpty()) {
            bound.put(binding, entity);
        }
        return this;
    }

    /**
     * Lays the sequence out from where a body stands and faces now: every place the sequence keys is measured from
     * there, forward being the way the body faces.
     *
     * @param entity the body to measure from; unwired, the script's own
     * @return the same playback
     * @implNote Unreal's {@code TransformOriginActor}; read once here, where Unreal reads it at every evaluation.
     */
    @ScriptCallable(
            name = "setSequenceOrigin",
            keywords = {"origin", "where", "place", "transform"})
    public SequencePlayback origin(@ScriptPin(defaultToSelf = true) @Nullable Entity entity) {
        return entity == null ? this : origin(SequenceOrigin.of(entity));
    }

    /** Lays the sequence out from {@code position}, facing {@code yaw} (degrees, as an entity's). */
    public SequencePlayback origin(Vec3 position, float yaw) {
        return origin(SequenceOrigin.at(position, yaw));
    }

    /**
     * Lays the sequence out from a place in the world: every place the sequence keys is measured from there.
     *
     * @param position the place
     * @param yaw      the way forward is, as an entity's yaw in degrees: 0 south, 90 west
     * @return the same playback
     * @implNote Unreal's {@code TransformOrigin}.
     */
    @ScriptCallable(
            name = "setSequenceOriginAt",
            keywords = {"origin", "where", "place", "transform"})
    public SequencePlayback originAt(Vector3dc position, float yaw) {
        return origin(new Vec3(position.x(), position.y(), position.z()), yaw);
    }

    public SequencePlayback origin(SequenceOrigin origin) {
        this.origin = origin;
        return this;
    }

    /** By role name: what those roles' keys are measured from instead of the sequence's origin (doc 69 §34). */
    final Map<String, SequenceOrigin> roleOrigins = new LinkedHashMap<>();

    /**
     * Gives one role an origin of its own: its position keys are measured from where a body stands and faces now, not
     * from the sequence's origin. Its own body is the usual one to give — the role then moves from wherever it stands.
     * Inside a section of its attach track it still follows what that names.
     *
     * @param role   the role's name, as the sequence's editor shows it
     * @param entity the body to measure from; unwired, the script's own
     * @return the same playback
     */
    @ScriptCallable(
            name = "setSequenceRoleOrigin",
            keywords = {"origin", "role", "relative", "offset", "where"})
    public SequencePlayback roleOrigin(String role, @ScriptPin(defaultToSelf = true) @Nullable Entity entity) {
        return entity == null
                ? this
                : roleOrigin(role, SequenceOrigin.at(entity.position(), Simulations.yawOf(entity)));
    }

    /**
     * Gives one role an origin of its own at a place in the world: its position keys are measured from there, facing
     * {@code yaw}, not from the sequence's origin.
     *
     * @param role     the role's name, as the sequence's editor shows it
     * @param position the place
     * @param yaw      the way forward is, as an entity's yaw in degrees: 0 south, 90 west
     * @return the same playback
     */
    @ScriptCallable(
            name = "setSequenceRoleOriginAt",
            keywords = {"origin", "role", "relative", "offset", "where"})
    public SequencePlayback roleOriginAt(String role, Vector3dc position, float yaw) {
        return roleOrigin(role, SequenceOrigin.at(new Vec3(position.x(), position.y(), position.z()), yaw));
    }

    public SequencePlayback roleOrigin(String role, SequenceOrigin origin) {
        if (role != null && !role.isEmpty() && origin != null) {
            roleOrigins.put(role, origin);
        }
        return this;
    }

    /**
     * Has two bodies play two of the sequence's roles, and lays the sequence out between them: from where the
     * attacker stands, facing the victim. What a finisher needs worked out before it is played.
     *
     * @param attackerRole the role the attacker plays
     * @param attacker     the body the sequence is laid out from
     * @param victimRole   the role the victim plays
     * @param victim       the body the attacker is turned to face
     * @return the same playback
     */
    @ScriptCallable(
            name = "layOutSequenceBetween",
            keywords = {"finisher", "paired", "execution", "attacker", "victim"})
    public SequencePlayback between(
            String attackerRole, @Nullable Entity attacker, String victimRole, @Nullable Entity victim) {
        return attacker == null || victim == null
                ? this
                : Sequences.pair(this, attackerRole, attacker, victimRole, victim);
    }

    /** Who looks through the sequence's cameras. */
    public SequencePlayback viewers(ServerPlayer... players) {
        viewers.addAll(List.of(players));
        return this;
    }

    public SequencePlayback viewers(Iterable<ServerPlayer> players) {
        players.forEach(viewers::add);
        return this;
    }

    /**
     * Has a player look through the sequence's cameras while it plays. Everyone else near sees it happen from where
     * they stand; with no viewer at all it has no shots, only what it does to the world.
     *
     * @param player the player; anything that is not a player is ignored
     * @return the same playback
     */
    @ScriptCallable(
            name = "addSequenceViewer",
            keywords = {"camera", "viewer", "watch", "cutscene"})
    public SequencePlayback viewer(@Nullable Entity player) {
        if (player instanceof ServerPlayer viewer && !viewers.contains(viewer)) {
            viewers.add(viewer);
        }
        return this;
    }

    /**
     * How fast it plays from the start: 1 as it was made, 0.5 at half speed.
     *
     * @param rate the speed; never backwards
     * @return the same playback
     */
    @ScriptCallable(name = "setSequenceStartRate")
    public SequencePlayback rate(float rate) {
        // NaN (a script's 0 / 0) would be a time that never reaches the end
        this.rate = Float.isFinite(rate) ? Math.max(0f, rate) : 1f;
        return this;
    }

    /**
     * Begins part-way in, without playing what comes before: nothing the sequence would have said up to and at that
     * moment is said.
     *
     * @param seconds how far in to begin
     * @return the same playback
     * @implNote Unreal's playback-settings {@code StartTime} ("Start Offset"). Unlike Unreal, a key exactly at the
     *     start time is not said (doc 69 §17.4).
     */
    @ScriptCallable(name = "setSequenceStartTime")
    public SequencePlayback startAt(float seconds) {
        this.startAt = Float.isFinite(seconds) ? Math.max(0f, seconds) : 0f;
        return this;
    }

    /**
     * Brings each body from where it stands to where the sequence has it over the first {@code seconds} of the
     * sequence, instead of putting it there at once: two fighters stepping onto their marks as a finisher begins. The
     * seconds are the sequence's own first ones: a playback begun further in than that (Set Sequence Start Time) has
     * its bodies on their marks at once.
     *
     * @param seconds how long the bodies take to reach their marks; 0 puts them there at once
     * @return the same playback
     */
    @ScriptCallable(name = "setSequenceApproach")
    public SequencePlayback approach(float seconds) {
        this.approach = Float.isFinite(seconds) ? Math.max(0f, seconds) : 0f;
        return this;
    }

    /** The bodies in these slots cannot be hurt while the sequence plays; what kills outright still does. */
    public SequencePlayback protect(String... bindings) {
        protect.addAll(List.of(bindings));
        return this;
    }

    /**
     * Keeps the body of one of the sequence's objects — a role's, or one it spawned — from being hurt while the
     * sequence plays; what kills outright still does.
     *
     * @param binding the object's name, as the sequence's editor shows it
     * @return the same playback
     */
    @ScriptCallable(name = "protectSequenceObject")
    public SequencePlayback protectSlot(String binding) {
        if (binding != null && !binding.isEmpty()) {
            protect.add(binding);
        }
        return this;
    }

    /** Starts held where it begins, until {@link SequencePlayer#resume}. */
    public SequencePlayback paused() {
        return startPaused(true);
    }

    /**
     * Starts it held on its first moment — its bodies on their marks, its camera taken — until Resume Sequence lets it
     * go on: a cutscene that waits for a line of dialogue, or for the player to be ready.
     *
     * @param paused held as it begins; off, it plays at once
     * @return the same playback
     * @implNote Unreal's {@code FMovieSceneSequencePlaybackSettings.bAutoPlay} turned the other way.
     */
    @ScriptCallable(name = "setSequenceStartPaused")
    public SequencePlayback startPaused(@ScriptPin(defaultValue = "true") boolean paused) {
        this.paused = paused;
        return this;
    }

    /**
     * Played to its end, it is held on its last moment rather than over: for an editor's preview, whose playhead
     * stays there on what the last moment shows. Nobody is told it finished.
     *
     * @implNote Unreal's {@code bPauseAtEnd}, which its editor has no need of (Sequencer evaluates the sequence
     *     itself); there the player says it finished as well.
     */
    SequencePlayback heldAtEnd() {
        this.heldAtEnd = true;
        return this;
    }

    /**
     * An editor's preview, which shows the sequence and must not do to the level what its events do there: the
     * director runs, but an event reaches it, the object's own scripts and the listeners only when its key says it is
     * {@linkplain EventTrack.Key#inPreview for the preview too}. A cosmetic event, which changes nothing but what a
     * client shows, fires as ever.
     *
     * @implNote Unreal's Sequencer makes the director in the editor too, and fires an event there only when its
     *     endpoint is marked Call In Editor ({@code MovieSceneEventSystems.cpp}).
     */
    SequencePlayback previewed() {
        this.previewed = true;
        return this;
    }

    @Nullable
    SequenceHandover takesOver;

    /** Takes the place of the playing that {@linkplain SequencePlayer#giveWay left} this; null for no other's. */
    SequencePlayback takesOver(@Nullable SequenceHandover from) {
        this.takesOver = from;
        return this;
    }

    /** Hears {@code name} said by the sequence's event tracks, on the server. */
    public SequencePlayback onEvent(String name, Consumer<SequenceEvent> listener) {
        events.computeIfAbsent(name, key -> new ArrayList<>()).add(listener);
        return this;
    }

    public SequencePlayback onEvent(Consumer<SequenceEvent> listener) {
        everyEvent.add(listener);
        return this;
    }

    /** Told when it is over: true for a sequence played to its end, false for one stopped before it. */
    public SequencePlayback onFinished(Consumer<Boolean> listener) {
        finished.add(listener);
        return this;
    }

    /**
     * Fills the slots, makes the spawns, evaluates the first moment and tells the clients near.
     *
     * @return null when there was no such sequence to play
     */
    @Nullable
    public SequencePlayer start() {
        return sequence == null ? null : Sequences.start(this, sequence);
    }

    /**
     * Starts it with two listeners for this start alone: there from its first moment like the others, but not kept for
     * a later start of the same playback. For whoever waits on one playing (a script task); taken off the player again
     * with {@link SequencePlayer#stopHearing} and {@link SequencePlayer#stopAwaiting}.
     */
    @Nullable
    SequencePlayer start(Consumer<SequenceEvent> hears, Consumer<Boolean> awaits) {
        if (sequence == null) {
            return null;
        }
        everyEvent.add(hears);
        finished.add(awaits);
        try {
            return Sequences.start(this, sequence);
        } finally {
            everyEvent.remove(hears);
            finished.remove(awaits);
        }
    }
}
