package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Playing sequences (doc 69): the way in from Java, which everything else — a script's nodes, the editor — goes
 * through.
 *
 * <pre>{@code
 * Sequences.define("mymod:finisher", Sequence.builder()...build());        // common setup, both sides
 *
 * SequencePlayer playing = Sequences.play(level, "mymod:finisher")         // on the server
 *         .bind("attacker", attacker)
 *         .bind("victim", victim)
 *         .origin(attacker)
 *         .viewers(player)
 *         .onEvent("kill", event -> victim.kill())
 *         .start();
 * }</pre>
 *
 * <p>A sequence is named by reference: one registered here from code ({@link #define}), which answers first, or an
 * {@code .es_sequence} asset. A name is what lets a server tell a client which sequence to play; one played without a
 * name ({@link #play(ServerLevel, Sequence)}) is sent whole instead.
 *
 * <p>From a script it is the same three steps as nodes: Create Sequence Playback, the nodes that say who and where
 * ({@link SequencePlayback}), and Play Sequence ({@link PlaySequenceTask}), which hands back the {@link SequencePlayer}.
 */
@ScriptClass(category = "es_sequence")
public final class Sequences {

    /** How far from a playback's origin a player is still told of it. */
    private static final double AUDIENCE_RANGE = 128;

    private static final Map<String, Sequence> DEFINED = new ConcurrentHashMap<>();

    /** The playbacks of each level, on either side. The level is the key and nothing here keeps it alive. */
    private static final Map<Level, List<SequencePlayer>> PLAYING = new WeakHashMap<>();

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    /** A client's count of the ticks its level has run, to a fraction: installed by the client, 0 anywhere else. */
    private static volatile DoubleSupplier clientClock = () -> 0;

    private Sequences() {}

    // ---- naming ----

    /**
     * Registers a sequence built in code under {@code ref}. From common setup, so both sides have it: a server names
     * it and each client plays its own copy.
     */
    public static Sequence define(String ref, Sequence sequence) {
        String key = ref.toLowerCase(Locale.ROOT);
        if (DEFINED.putIfAbsent(key, sequence) != null) {
            throw new IllegalStateException("a sequence is already registered as '" + ref + "'");
        }
        return sequence;
    }

    /** The sequence {@code ref} names on this side: one registered from code first, else an asset. Null for none. */
    @Nullable
    public static Sequence find(@Nullable String ref, boolean clientSide) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        Sequence defined = DEFINED.get(ref.toLowerCase(Locale.ROOT));
        return defined != null ? defined : ESAssets.installed(clientSide).get(ESAssetKinds.SEQUENCE, ref);
    }

    // ---- playing ----

    /** Sets up a playing of the sequence {@code ref} names; nothing happens until {@link SequencePlayback#start}. */
    public static SequencePlayback play(ServerLevel level, String ref) {
        Sequence sequence = find(ref, false);
        if (sequence == null) {
            WarnOnce.warn("sequence-missing:" + ref, "[es] there is no sequence '{}' to play", ref);
        }
        return new SequencePlayback(level, sequence, ref);
    }

    /** The same for a sequence with no name: sent whole to every client told of it. */
    public static SequencePlayback play(ServerLevel level, Sequence sequence) {
        return new SequencePlayback(level, sequence, "");
    }

    /** What is playing in {@code level} on this side — a copy. */
    public static List<SequencePlayer> playing(Level level) {
        synchronized (PLAYING) {
            List<SequencePlayer> players = PLAYING.get(level);
            return players == null ? List.of() : List.copyOf(players);
        }
    }

    /** Stops everything playing in {@code level}; how many there were. */
    public static int stopAll(ServerLevel level) {
        List<SequencePlayer> players = playing(level);
        for (SequencePlayer player : players) {
            player.stop();
        }
        return players.size();
    }

    /** The playback of {@code level} that both sides name {@code id}, or null once it is over. */
    @Nullable
    public static SequencePlayer byId(Level level, int id) {
        for (SequencePlayer player : playing(level)) {
            if (player.id() == id) {
                return player;
            }
        }
        return null;
    }

    private static void add(SequencePlayer player) {
        synchronized (PLAYING) {
            PLAYING.computeIfAbsent(player.level(), key -> new ArrayList<>()).add(player);
        }
    }

    // ---- the server's side ----

    static SequencePlayer start(SequencePlayback playback, Sequence sequence) {
        ServerLevel level = playback.level;
        SequencePlayer player =
                new SequencePlayer(NEXT_ID.getAndIncrement(), sequence, playback.ref, level, playback.origin, false);
        playback.bound.forEach((name, entity) -> {
            SequenceBinding binding = sequence.binding(name);
            if (binding == null) {
                WarnOnce.warn(
                        "sequence-bind:" + playback.ref + ":" + name,
                        "[es] sequence '{}' has no binding '{}' to bind",
                        playback.ref,
                        name);
            } else if (entity.level() != level) {
                // its marks are places of this level: a body of another would be put at them there
                WarnOnce.warn(
                        "sequence-bind-level:" + playback.ref + ":" + name,
                        "[es] sequence '{}' is played in one level and '{}' bound to a body of another; left unbound",
                        playback.ref,
                        name);
            } else {
                player.bind(binding.id(), SequenceTarget.of(entity));
            }
        });
        for (ServerPlayer viewer : playback.viewers) {
            player.addViewer(viewer.getUUID());
        }
        player.approach(playback.approach);
        for (String name : playback.protect) {
            SequenceBinding binding = sequence.binding(name);
            if (binding != null) {
                player.protect(binding.id());
            }
        }
        playback.events.forEach((name, listeners) -> listeners.forEach(each -> player.onEvent(name, each)));
        playback.everyEvent.forEach(player::onEvent);
        playback.finished.forEach(player::onFinished);
        add(player);
        // part-way in is arrived at, not played to: nothing before it is said
        begin(player, Math.min(playback.startAt, sequence.duration()), playback.rate, playback.paused, 0);
        if (!player.isFinished()) {
            tell(player);
        }
        return player;
    }

    /**
     * Begins {@code player}, or ends it at once if it cannot be begun: a track that throws as it starts (another mod's,
     * a spawned prefab's own script) must not leave a playback half made, ticking on and holding its bodies with
     * nobody left who knows to stop it.
     */
    private static void begin(SequencePlayer player, float startAt, float rate, boolean paused, double nowTicks) {
        try {
            player.begin(startAt, rate, paused, nowTicks);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] sequence '{}' threw as it began; the playback is stopped", player.ref(), e);
            player.end(false);
        }
    }

    /**
     * A sequence for two, laid out between them: from where {@code attacker} stands, facing {@code victim}, with
     * each in its slot. What every finisher needs worked out before it can be played; the rest is said on what comes
     * back — who watches, what the kill does, {@link SequencePlayback#approach} to have the two step onto their marks
     * rather than be put on them, {@link SequencePlayback#protect} for whoever is not to be hurt meanwhile.
     *
     * <p>Whether the two may be played on at all — near enough, the right way round, room to stand — is the caller's
     * to say, before calling.
     *
     * @implNote The thin half of Unreal's Contextual Animation (doc 69 §7): no asset of roles and variants, and no
     *     selection of one by distance and angle.
     */
    public static SequencePlayback playPaired(
            ServerLevel level,
            Sequence sequence,
            String attackerSlot,
            Entity attacker,
            String victimSlot,
            Entity victim) {
        return pair(play(level, sequence), attackerSlot, attacker, victimSlot, victim);
    }

    /** The same, for a sequence by the name it is registered or filed under. */
    public static SequencePlayback playPaired(
            ServerLevel level, String ref, String attackerSlot, Entity attacker, String victimSlot, Entity victim) {
        return pair(play(level, ref), attackerSlot, attacker, victimSlot, victim);
    }

    static SequencePlayback pair(
            SequencePlayback playback, String attackerSlot, Entity attacker, String victimSlot, Entity victim) {
        Vec3 between = victim.position().subtract(attacker.position());
        // the way the attacker faces already, for two standing on the same spot
        float yaw = between.horizontalDistanceSqr() < 1e-6
                ? attacker.getYRot()
                : (float) Math.toDegrees(Math.atan2(-between.x, between.z));
        return playback.bind(attackerSlot, attacker).bind(victimSlot, victim).origin(attacker.position(), yaw);
    }

    /**
     * Sets up a playing of a sequence: what Bind Sequence Role, Set Sequence Origin and the nodes beside them are given,
     * and Play Sequence begins. On the server alone; a client's script is handed nothing, and the nodes after it do
     * nothing with that.
     *
     * @param run      the run
     * @param sequence the sequence to play
     * @return the playback, not yet begun
     * @implNote Unreal's {@code CreateLevelSequencePlayer}, for what it hands back before {@code Play}.
     */
    @Nullable
    @ScriptCallable(
            name = "createSequencePlayback",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"cutscene", "cinematic", "finisher", "play", "sequence"})
    public static SequencePlayback createPlayback(
            ScriptContext run, @ScriptPin(kind = "asset:" + ESAssetKinds.SEQUENCE_ID) String sequence) {
        // the run's own word for "server" counts a client-only prefab with no host as one: the level is what says
        return run.level() instanceof ServerLevel level && sequence != null && !sequence.isEmpty()
                ? play(level, sequence)
                : null;
    }

    /**
     * Whether a sequence has this body for the while: it plays a role the sequence moves or animates, or was spawned by
     * it to be, and does not move itself until the sequence lets it go.
     *
     * @param entity the body; unwired, the script's own
     * @return whether a sequence playing in its level has it
     */
    @ScriptCallable(
            name = "isHeldBySequence",
            pure = true,
            keywords = {"cutscene", "busy", "held"})
    public static boolean holds(@ScriptPin(defaultToSelf = true) @Nullable Entity entity) {
        if (entity == null) {
            return false;
        }
        for (SequencePlayer player : playing(entity.level())) {
            if (player.holds(entity)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code player}'s client no longer has any playback it was told of (it left the server, or the level): forgotten
     * as told, so that one who comes back is told again of what is still playing.
     */
    static void forget(ServerPlayer player) {
        forget(player, false);
    }

    /**
     * As {@link #forget}, of the playbacks of every level but the one {@code player} is in now: a respawn, which takes
     * a client's level from it only when it is into another. One still in its level has its playbacks still, and
     * forgotten here would not be told when they stop.
     */
    static void forgetElsewhere(ServerPlayer player) {
        forget(player, true);
    }

    private static void forget(ServerPlayer player, boolean elsewhereOnly) {
        List<SequencePlayer> all = new ArrayList<>();
        synchronized (PLAYING) {
            PLAYING.values().forEach(all::addAll);
        }
        for (SequencePlayer each : all) {
            if (!each.isClient() && !(elsewhereOnly && each.level() == player.level())) {
                each.told().remove(player.getUUID());
            }
        }
    }

    /** Once a level tick, on a server: {@code ESEntityTicker}. */
    public static void tick(Level level) {
        if (level.isClientSide()) {
            return;
        }
        boolean runs = level.tickRateManager().runsNormally();
        // once a second its clients hear where it is: one whose ticks ran faster or slower than the server's is put
        // right, and one in step ignores it (SequencePlayer.sync)
        boolean say = level.getGameTime() % SAY_EVERY == 0;
        for (SequencePlayer player : playing(level)) {
            player.tick(runs);
            if (say && player.isPlaying()) {
                changed(player);
            }
            if (say && !player.isFinished()) {
                // and whoever has come near since it began is told of it as it is now: a client told part of the
                // way through goes to where it is without playing what it missed
                tell(player);
            }
        }
    }

    private static final int SAY_EVERY = 20;

    /** The players told that {@code player} began who are still on the server, wherever they have gone since. */
    private static List<ServerPlayer> told(SequencePlayer player) {
        List<ServerPlayer> told = new ArrayList<>();
        if (player.level() instanceof ServerLevel level) {
            for (UUID each : player.told()) {
                ServerPlayer found = level.getServer().getPlayerList().getPlayer(each);
                if (found != null) {
                    told.add(found);
                }
            }
        }
        return told;
    }

    /**
     * Whoever should hear of {@code player}: its viewers wherever they are in the level, and anyone near its origin or
     * near a body it has. The bodies as well as the origin: a sequence played on a body with no origin said is laid
     * out from the level's own zero, which is near nobody.
     */
    private static List<ServerPlayer> audience(SequencePlayer player) {
        List<ServerPlayer> audience = new ArrayList<>();
        if (player.level() instanceof ServerLevel level) {
            List<Vec3> near = new ArrayList<>();
            near.add(player.origin().position());
            for (SequenceTarget target : player.targets().values()) {
                Entity body = target.entity();
                if (body != null) {
                    near.add(body.position());
                }
            }
            for (ServerPlayer each : level.players()) {
                if (player.viewers().contains(each.getUUID()) || isNear(each.position(), near)) {
                    audience.add(each);
                }
            }
        }
        return audience;
    }

    private static boolean isNear(Vec3 position, List<Vec3> places) {
        for (Vec3 place : places) {
            if (position.closerThan(place, AUDIENCE_RANGE)) {
                return true;
            }
        }
        return false;
    }

    private static void tell(SequencePlayer player) {
        List<SequencePayloads.Bound> bound = new ArrayList<>();
        player.targets().forEach((binding, target) -> {
            Entity entity = target.entity();
            if (entity != null) {
                bound.add(new SequencePayloads.Bound(binding, entity.getId()));
            }
        });
        for (ServerPlayer each : audience(player)) {
            if (player.told().contains(each.getUUID())) {
                continue;
            }
            player.told().add(each.getUUID());
            ESPackets.sendTo(
                    each,
                    new SequencePayloads.Start(
                            player.id(),
                            player.ref(),
                            player.ref().isEmpty() ? SequenceCodec.write(player.sequence()) : null,
                            player.origin().position(),
                            new Quaternionf(player.origin().rotation()),
                            player.time(),
                            player.rate(),
                            player.status() == SequencePlayer.Status.PAUSED,
                            player.viewers().contains(each.getUUID()),
                            player.approach(),
                            player.seeks(),
                            bound));
        }
    }

    /** A server's playback was paused, resumed, moved or changed speed. */
    static void changed(SequencePlayer player) {
        if (player.isClient() || player.isFinished()) {
            return;
        }
        SequencePayloads.State state = new SequencePayloads.State(
                player.id(),
                player.time(),
                player.rate(),
                player.status() == SequencePlayer.Status.PAUSED,
                player.seeks());
        for (ServerPlayer each : told(player)) {
            ESPackets.sendTo(each, state);
        }
    }

    /** A playback is over on its side: forgotten here, and a server's clients are told. */
    static void ended(SequencePlayer player, boolean completed) {
        synchronized (PLAYING) {
            List<SequencePlayer> players = PLAYING.get(player.level());
            if (players != null) {
                players.remove(player);
            }
        }
        if (!player.isClient()) {
            SequencePayloads.Stop stop = new SequencePayloads.Stop(player.id(), completed);
            for (ServerPlayer each : told(player)) {
                ESPackets.sendTo(each, stop);
            }
        }
    }

    /** More rounds than any chain of "when this one stops, play that one" is long; past it, the rest is dropped. */
    private static final int UNLOAD_ROUNDS = 8;

    /**
     * A level is going: what played in it is over, with nobody left to tell. Round again while there is anything: a
     * listener told its playback stopped may play another, and that one too would hold its bodies in a level that is
     * gone.
     */
    public static void unload(Level level) {
        for (int round = 0; round < UNLOAD_ROUNDS; round++) {
            List<SequencePlayer> players = playing(level);
            if (players.isEmpty()) {
                break;
            }
            for (SequencePlayer player : players) {
                player.end(false);
            }
        }
        synchronized (PLAYING) {
            PLAYING.remove(level);
        }
    }

    // ---- a client's side ----

    /** How a client counts the ticks its level has run; the client's setup installs it. */
    public static void installClientClock(DoubleSupplier clock) {
        clientClock = clock;
    }

    /** Once a frame, on a client. */
    public static void frame(Level level) {
        double now = clientClock.getAsDouble();
        for (SequencePlayer player : playing(level)) {
            player.frame(now);
        }
    }

    static void receive(Level level, SequencePayloads.Start start) {
        if (byId(level, start.id()) != null) {
            return;
        }
        Sequence sequence = start.inline() != null ? SequenceCodec.read(start.inline()) : find(start.ref(), true);
        if (sequence == null) {
            WarnOnce.warn(
                    "sequence-missing-client:" + start.ref(),
                    "[es] the server plays sequence '{}', which this client has not got",
                    start.ref());
            return;
        }
        SequencePlayer player = new SequencePlayer(
                start.id(),
                sequence,
                start.ref(),
                level,
                new SequenceOrigin(start.origin(), start.rotation()),
                start.viewer());
        for (SequencePayloads.Bound bound : start.bindings()) {
            player.bind(bound.binding(), SequenceTarget.ofNetworkId(level, bound.entity()));
        }
        player.approach(start.approach());
        add(player);
        player.seeks(start.seeks());
        begin(player, start.time(), start.rate(), start.paused(), clientClock.getAsDouble());
    }

    static void receive(Level level, SequencePayloads.State state) {
        SequencePlayer player = byId(level, state.id());
        if (player != null) {
            player.sync(state.time(), state.rate(), state.paused(), state.seeks(), clientClock.getAsDouble());
        }
    }

    static void receive(Level level, SequencePayloads.Stop stop) {
        SequencePlayer player = byId(level, stop.id());
        if (player != null) {
            player.end(stop.completed());
        }
    }

    /** For a test that registers a sequence of its own and must leave the registry as it found it. */
    public static void undefine(String ref) {
        DEFINED.remove(ref.toLowerCase(Locale.ROOT));
    }
}
