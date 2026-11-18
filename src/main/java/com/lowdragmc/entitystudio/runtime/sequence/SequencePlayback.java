package com.lowdragmc.entitystudio.runtime.sequence;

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

/**
 * A playing of a sequence being set up ({@link Sequences#play}): who fills its slots, where it is laid out from, who
 * looks through its cameras, who listens. Nothing happens until {@link #start}.
 *
 * <p>Listeners are given here rather than to the player it returns, so that what the sequence says at its very first
 * moment is heard.
 */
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
    float approach;
    final List<String> protect = new ArrayList<>();

    SequencePlayback(ServerLevel level, @Nullable Sequence sequence, String ref) {
        this.level = level;
        this.sequence = sequence;
        this.ref = ref;
    }

    /** Fills the slot named {@code binding} with {@code entity}. */
    public SequencePlayback bind(String binding, Entity entity) {
        bound.put(binding, entity);
        return this;
    }

    /** Lays the sequence out from where {@code entity} stands and faces now. */
    public SequencePlayback origin(Entity entity) {
        return origin(SequenceOrigin.of(entity));
    }

    /** Lays the sequence out from {@code position}, facing {@code yaw} (degrees, as an entity's). */
    public SequencePlayback origin(Vec3 position, float yaw) {
        return origin(SequenceOrigin.at(position, yaw));
    }

    public SequencePlayback origin(SequenceOrigin origin) {
        this.origin = origin;
        return this;
    }

    /** Who looks through the sequence's cameras. Everyone else near sees it from where they stand. */
    public SequencePlayback viewers(ServerPlayer... players) {
        viewers.addAll(List.of(players));
        return this;
    }

    public SequencePlayback viewers(Iterable<ServerPlayer> players) {
        players.forEach(viewers::add);
        return this;
    }

    /** How fast it plays: 1 as authored. */
    public SequencePlayback rate(float rate) {
        this.rate = Math.max(0f, rate);
        return this;
    }

    /**
     * Brings each body from where it stands to where the sequence has it over the first {@code seconds}, instead of
     * putting it there at once: two fighters stepping onto their marks as a finisher begins.
     */
    public SequencePlayback approach(float seconds) {
        this.approach = Math.max(0f, seconds);
        return this;
    }

    /** The bodies in these slots cannot be hurt while the sequence plays; what kills outright still does. */
    public SequencePlayback protect(String... bindings) {
        protect.addAll(List.of(bindings));
        return this;
    }

    /** Starts held at its first moment, until {@link SequencePlayer#resume}. */
    public SequencePlayback paused() {
        this.paused = true;
        return this;
    }

    /** Hears {@code name} said by the sequence's event tracks, on the server. */
    public SequencePlayback onEvent(String name, Consumer<SequenceEvent> listener) {
        events.computeIfAbsent(name, key -> new ArrayList<>()).add(listener);
        return this;
    }

    /** Hears everything its event tracks say. */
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
     * Starts it: slots filled, spawns made, its first moment evaluated, and the clients near told.
     *
     * @return the playback, or null when there was no such sequence to play
     */
    @Nullable
    public SequencePlayer start() {
        return sequence == null ? null : Sequences.start(this, sequence);
    }
}
