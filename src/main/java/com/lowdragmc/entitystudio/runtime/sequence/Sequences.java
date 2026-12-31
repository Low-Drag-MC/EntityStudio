package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRegistry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.sequence.track.TransformTrack;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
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
 * Sequences.register("mymod:finisher", Sequence.builder()...build());      // common setup, both sides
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
 * <p>A sequence is named by reference: one registered here from code ({@link #register}), which answers first, or an
 * {@code .es_sequence} asset. A name is what lets a server tell a client which sequence to play; one played without a
 * name ({@link #play(ServerLevel, Sequence)}) is sent whole instead.
 *
 * <p>From a script it is the same three steps as nodes: Create Sequence Playback, the nodes that say who and where
 * ({@link SequencePlayback}), and Play Sequence ({@link PlaySequenceTask}), which hands back the {@link SequencePlayer}.
 */
@ScriptClass(category = "es_sequence")
public final class Sequences {

    /** Blocks from a playback's origin or from a body it has within which a player is told of it. */
    private static final double AUDIENCE_RANGE = 128;

    private static final AssetRegistry<Sequence> REGISTRY = AssetRegistry.of(ESAssetKinds.SEQUENCE);

    /** Per level, on either side; weak keys, so nothing here keeps a level alive. */
    private static final Map<Level, List<SequencePlayer>> PLAYING = new WeakHashMap<>();

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    /** A client's count of the ticks its level has run, to a fraction: installed by the client, 0 anywhere else. */
    private static volatile DoubleSupplier clientClock = () -> 0;

    private Sequences() {}

    /**
     * Registers a sequence built in code under {@code ref}, case-insensitively. From common setup, so both sides have
     * it: a server names it and each client plays its own copy.
     *
     * @throws IllegalStateException when another sequence took the name
     */
    public static Sequence register(String ref, Sequence sequence) {
        if (REGISTRY.register(ref.toLowerCase(Locale.ROOT), sequence) != sequence) {
            throw new IllegalStateException("a sequence is already registered as '" + ref + "'");
        }
        return sequence;
    }

    public static void unregister(String ref) {
        REGISTRY.unregister(ref.toLowerCase(Locale.ROOT));
    }

    /** Whether a sequence is registered under {@code ref}, in either spelling and any case. */
    public static boolean has(@Nullable String ref) {
        return registered(ref) != null;
    }

    /** Every registered id, in registration order. */
    public static List<String> ids() {
        return REGISTRY.ids();
    }

    /** One registered from code first, else an asset; null for none. */
    @Nullable
    public static Sequence find(@Nullable String ref, boolean clientSide) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        Sequence registered = registered(ref);
        return registered != null ? registered : ESAssets.installed(clientSide).get(ESAssetKinds.SEQUENCE, ref);
    }

    @Nullable
    private static Sequence registered(@Nullable String ref) {
        if (ref == null) {
            return null;
        }
        Sequence registered = REGISTRY.get(ref);
        return registered != null
                ? registered
                : REGISTRY.get(RegistryRefs.bareId(ref).toLowerCase(Locale.ROOT));
    }

    /** Sets up a playing of the sequence {@code ref} names; nothing happens until {@link SequencePlayback#start}. */
    public static SequencePlayback play(ServerLevel level, String ref) {
        Sequence sequence = find(ref, false);
        if (sequence == null) {
            WarnOnce.warn("sequence-missing:" + ref, "there is no sequence '{}' to play", ref);
        }
        return new SequencePlayback(level, sequence, ref);
    }

    /** The same for a sequence with no name: sent whole to every client told of it. */
    public static SequencePlayback play(ServerLevel level, Sequence sequence) {
        return new SequencePlayback(level, sequence, "");
    }

    /** A copy of what is playing in {@code level} on this side. */
    public static List<SequencePlayer> playing(Level level) {
        synchronized (PLAYING) {
            List<SequencePlayer> players = PLAYING.get(level);
            return players == null ? List.of() : List.copyOf(players);
        }
    }

    /**
     * Every sequence playing in the script's level, each a playback to pause, stop or ask about. On a server, what it
     * plays; on a client, the copies it was told of.
     *
     * @return what plays now, in the order it began
     * @implNote Unreal has no list of every sequence player; a level keeps its {@code ALevelSequenceActor}s, found with
     *     Get All Actors Of Class.
     */
    @ScriptCallable(
            name = "getPlayingSequences",
            pure = true,
            keywords = {"cutscene", "all", "list", "sequence"})
    public static List<SequencePlayer> playingIn(ScriptContext run) {
        Level level = run.level();
        return level == null ? List.of() : playing(level);
    }

    /**
     * Stops every sequence playing in the script's level: what each put is put back, what each spawned is taken away,
     * the bodies each held are their own again. A level changing over (a boss phase, a reset) is the use.
     *
     * @return how many were stopped
     */
    @ScriptCallable(
            name = "stopAllSequences",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"cutscene", "all", "stop", "sequence"})
    public static int stopAllIn(ScriptContext run) {
        return run.level() instanceof ServerLevel level ? stopAll(level) : 0;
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

    static SequencePlayer start(SequencePlayback playback, Sequence sequence) {
        ServerLevel level = playback.level;
        SequencePlayer player =
                new SequencePlayer(NEXT_ID.getAndIncrement(), sequence, playback.ref, level, playback.origin, false);
        playback.bound.forEach((name, entity) -> {
            SequenceBinding binding = sequence.binding(name);
            if (binding == null) {
                WarnOnce.warn(
                        "sequence-bind:" + playback.ref + ":" + name,
                        "sequence '{}' has no binding '{}' to bind",
                        playback.ref,
                        name);
            } else if (binding.disabled()) {
                // left out of the playing: its body is nobody's to hold
                return;
            } else if (entity.level() != level) {
                // its marks are places in this level; a body of another level would be put at them there
                WarnOnce.warn(
                        "sequence-bind-level:" + playback.ref + ":" + name,
                        "sequence '{}' is played in one level and '{}' bound to a body of another; left unbound",
                        playback.ref,
                        name);
            } else {
                player.bind(binding.id(), SequenceTarget.of(entity));
            }
        });
        originsOf(player, playback);
        for (ServerPlayer viewer : playback.viewers) {
            player.addViewer(viewer.getUUID());
        }
        player.approach(playback.approach);
        player.heldAtEnd(playback.heldAtEnd);
        player.previewed(playback.previewed);
        player.takesOver(playback.takesOver);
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
        begin(player, Math.min(playback.startAt, sequence.duration()), playback.rate, playback.paused);
        if (!player.isFinished()) {
            tell(player, playback.takesOver);
        }
        return player;
    }

    /**
     * The bindings measured from an origin of their own (doc 69 §34), before anything is placed: one the playback gives,
     * else where a body bound to a binding whose transform track is measured from its start stands and faces now.
     * What the playback makes itself (a spawn, a camera) begins at the origin, so its start is that.
     */
    private static void originsOf(SequencePlayer player, SequencePlayback playback) {
        playback.roleOrigins.forEach((name, own) -> {
            SequenceBinding binding = player.sequence().binding(name);
            if (binding == null) {
                WarnOnce.warn(
                        "sequence-role-origin:" + playback.ref + ":" + name,
                        "sequence '{}' has no binding '{}' to give an origin",
                        playback.ref,
                        name);
            } else {
                player.origin(binding.id(), own);
            }
        });
        for (SequenceBinding binding : player.sequence().bindings()) {
            TransformTrack transform = TransformTrack.of(binding);
            // the body bound, whether or not its lifetime has it in yet: it starts from where it stands now
            SequenceTarget target = player.targets().get(binding.id());
            Entity body = target == null ? null : target.entity();
            if (transform != null
                    && transform.from() == TransformTrack.From.START
                    && body != null
                    && !playback.roleOrigins.containsKey(binding.name())) {
                player.origin(binding.id(), SequenceOrigin.at(body.position(), Simulations.yawOf(body)));
            }
        }
    }

    /**
     * Begins {@code player}, or ends it at once if that throws: a track that throws as it starts (another mod's, a
     * spawned prefab's script) must not leave a half-made playback ticking on and holding its bodies with nobody who
     * knows to stop it.
     */
    private static void begin(SequencePlayer player, float startAt, float rate, boolean paused) {
        try {
            player.begin(startAt, rate, paused);
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.error("[es] sequence '{}' threw as it began; the playback is stopped", player.ref(), e);
            player.end(false);
        }
    }

    /**
     * A sequence for two, laid out from where {@code attacker} stands facing {@code victim}, each in its slot. The rest
     * is set on what comes back: viewers, what the kill does, {@link SequencePlayback#approach} to have the two step
     * onto their marks, {@link SequencePlayback#protect} for whoever must not be hurt meanwhile.
     *
     * <p>Whether the two may be played on at all (near enough, the right way round, room to stand) is the caller's to
     * check first.
     *
     * @implNote The thin half of Unreal's Contextual Animation (doc 69 §7): no asset of roles and variants, and no
     *     selection by distance and angle.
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

    /** The same, for a sequence by name. */
    public static SequencePlayback playPaired(
            ServerLevel level, String ref, String attackerSlot, Entity attacker, String victimSlot, Entity victim) {
        return pair(play(level, ref), attackerSlot, attacker, victimSlot, victim);
    }

    static SequencePlayback pair(
            SequencePlayback playback, String attackerSlot, Entity attacker, String victimSlot, Entity victim) {
        Vec3 between = victim.position().subtract(attacker.position());
        // the way the attacker faces already, for two standing on the same spot
        float yaw = between.horizontalDistanceSqr() < 1e-6
                ? Simulations.yawOf(attacker)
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
     * @implNote Unreal's {@code CreateLevelSequencePlayer}, before {@code Play}.
     */
    @Nullable
    @ScriptCallable(
            name = "createSequencePlayback",
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"cutscene", "cinematic", "finisher", "play", "sequence"})
    public static SequencePlayback createPlayback(
            ScriptContext run, @ScriptPin(kind = "asset:" + ESAssetKinds.SEQUENCE_ID) String sequence) {
        // the run's own notion of "server" counts a client-only prefab with no host as one; the level is what tells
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

    /** Whether a sequence playing in its level puts this body somewhere ({@link SequencePlayer#places}). */
    public static boolean places(@Nullable Entity entity) {
        if (entity == null) {
            return false;
        }
        for (SequencePlayer player : playing(entity.level())) {
            if (player.places(entity)) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code player}'s client has lost every playback it was told of (it left the server or the level): no longer
     * marked as told, so on coming back it is told again of what still plays.
     */
    static void forget(ServerPlayer player) {
        forget(player, false);
    }

    /**
     * As {@link #forget}, but only for levels other than the one {@code player} is in now: a respawn takes a client's
     * level only when it is into another. The current level's playbacks are still on the client, and forgotten here
     * they would never be told to stop.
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
        // once a second clients hear where it is: one that drifted is put right, one in step ignores it
        // (SequencePlayer.sync)
        boolean say = level.getGameTime() % SAY_EVERY == 0;
        for (SequencePlayer player : playing(level)) {
            player.tick(runs);
            if (say && player.isPlaying()) {
                changed(player);
            }
            if (say && !player.isFinished()) {
                // and anyone come near since is told of it as it is now, joining part-way without playing what it
                // missed
                tell(player, null);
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
     * Whoever should hear of {@code player}: its viewers anywhere in the level, and anyone near its origin or a body it
     * has. Bodies too, because a sequence played with no origin given is laid out from the level's zero, near nobody.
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

    /** @param from what it takes over as it begins: its clients put it in the place of what they were told of before */
    private static void tell(SequencePlayer player, @Nullable SequenceHandover from) {
        List<SequencePayloads.Bound> bound = new ArrayList<>();
        player.targets().forEach((binding, target) -> {
            Entity entity = target.entity();
            if (entity != null) {
                bound.add(new SequencePayloads.Bound(binding, entity.getId()));
            }
        });
        List<SequencePayloads.Origin> origins = new ArrayList<>();
        player.origins()
                .forEach((binding, own) -> origins.add(
                        new SequencePayloads.Origin(binding, own.position(), new Quaternionf(own.rotation()))));
        for (ServerPlayer each : audience(player)) {
            if (player.told().contains(each.getUUID())) {
                continue;
            }
            player.told().add(each.getUUID());
            boolean replaces = from != null && from.told().remove(each.getUUID());
            ESPackets.sendTo(
                    each,
                    new SequencePayloads.Start(
                            player.id(),
                            replaces ? from.id() : SequencePayloads.Start.NONE,
                            player.isPreview(),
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
                            player.seed(),
                            bound,
                            origins));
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

    /** A server's playback made a body for a slot while playing, or took one away. */
    static void rebound(SequencePlayer player, UUID binding) {
        if (player.isClient() || player.isFinished()) {
            return;
        }
        SequenceTarget target = player.targets().get(binding);
        Entity body = target == null ? null : target.entity();
        SequencePayloads.Rebind rebind =
                new SequencePayloads.Rebind(player.id(), binding, body == null ? -1 : body.getId());
        for (ServerPlayer each : told(player)) {
            ESPackets.sendTo(each, rebind);
        }
    }

    /** A playback is over on its side: forgotten here, and a server's clients are told. */
    static void ended(SequencePlayer player, boolean completed) {
        gone(player);
        tellEnded(player, completed);
    }

    static void gone(SequencePlayer player) {
        synchronized (PLAYING) {
            List<SequencePlayer> players = PLAYING.get(player.level());
            if (players != null) {
                players.remove(player);
            }
        }
    }

    static void tellEnded(SequencePlayer player, boolean completed) {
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
     * A level is going: everything played in it ends, with nobody left to tell. Repeated while anything is left: a
     * listener told its playback stopped may start another, which would also hold its bodies in a level that is gone.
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
        SequencePlayer before = byId(level, start.replaces());
        Sequence sequence = start.inline() != null ? SequenceCodec.read(start.inline()) : find(start.ref(), true);
        if (sequence == null) {
            WarnOnce.warn(
                    "sequence-missing-client:" + start.ref(),
                    "the server plays sequence '{}', which this client has not got",
                    start.ref());
            if (before != null) {
                before.end(false);
            }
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
        for (SequencePayloads.Origin own : start.origins()) {
            player.origin(own.binding(), new SequenceOrigin(own.position(), own.rotation()));
        }
        player.approach(start.approach());
        player.previewed(start.preview());
        player.seeks(start.seeks());
        SequenceHandover left = before == null ? null : before.giveWay();
        player.takesOver(left);
        player.seed(start.seed());
        add(player);
        try {
            begin(player, start.time(), start.rate(), start.paused());
        } finally {
            if (left != null) {
                left.close();
                SequencePreviews.shownAs(start.replaces(), start.id());
            }
        }
    }

    static void receive(Level level, SequencePayloads.Rebind rebind) {
        SequencePlayer player = byId(level, rebind.id());
        if (player != null) {
            player.rebind(
                    rebind.binding(), rebind.entity() < 0 ? null : SequenceTarget.ofNetworkId(level, rebind.entity()));
        }
    }

    static void receive(Level level, SequencePayloads.State state) {
        SequencePlayer player = byId(level, state.id());
        if (player != null) {
            player.sync(state.time(), state.rate(), state.paused(), state.seeks());
        }
    }

    static void receive(ServerPlayer from, SequencePayloads.Claim claim) {
        SequencePlayer player = byId(from.level(), claim.id());
        if (player != null) {
            player.claimed(from, claim);
        }
    }

    static void receive(Level level, SequencePayloads.Stop stop) {
        SequencePlayer player = byId(level, stop.id());
        if (player != null) {
            player.end(stop.completed());
        }
    }
}
