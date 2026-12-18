package com.lowdragmc.entitystudio.runtime.sequence;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacement;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacements;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Plays a sequence in the scene its body is in (doc 69 §31, §32): each time the scene is put into a world or simulated,
 * its roles played by the scene's own objects, the sequence laid out at the scene's origin where the scene was put —
 * so what its editor keyed in the scene's numbers lands where it was keyed — or on an anchor of it, or on this body. A
 * cutscene that belongs to an arena, whichever arena it is.
 *
 * <ul>
 *   <li>Who plays each role: an object of the scene the body is in, by its id there, found through the placement that
 *       put it in ({@link ScenePlacement}). One the scene keeps for later is brought in as the sequence starts — the
 *       boss that comes in with its cutscene.</li>
 *   <li>When: of its own accord once the scene's objects are in (once for each body: a body loaded again does not play
 *       it again), or only when a script says so.</li>
 *   <li>Who looks through its cameras: nobody, the players near it as it starts, or everyone in its level.</li>
 * </ul>
 *
 * <p>The server's: a client's copy does nothing, as the clients are told of what plays.
 *
 * @implNote Unreal's {@code ALevelSequenceActor}: its playback settings ({@code LevelSequenceActor.h:84}, auto play
 *     and loop count), its sequence ({@code :91}), its binding overrides ({@code :106}) and its transform origin
 *     ({@code :113}, {@code :121}). Unreal binds an actor in the level itself; here a scene's object, as placed.
 */
@ScriptClass(category = "es_sequence")
public class SequencePlayerComponent extends ESComponent {

    public static final String TYPE = "sequence_player";

    /** The tag on a body whose player has played of its own accord: a body loaded again does not play it again. */
    static final String PLAYED_TAG = "es.sequence_played.";

    /** How long it waits for the scene's objects to come in before it plays with those that have. */
    private static final int WAIT_TICKS = 100;

    /** Who looks through the sequence's cameras. */
    public enum Viewers {
        /** Nobody: it plays on its bodies, and the view stays each player's own. */
        NOBODY,
        /** The players within {@link #radius} blocks of where it is laid out, as it starts. */
        NEARBY,
        /** Every player in its level as it starts. */
        LEVEL
    }

    /** Who plays a role: the role's name, and an object of the scene by its id (a UUID's text). */
    public record RoleObject(String role, String object) {

        public static final Codec<RoleObject> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.STRING.fieldOf("role").forGetter(RoleObject::role),
                        Codec.STRING.fieldOf("object").forGetter(RoleObject::object))
                .apply(instance, RoleObject::new));

        public RoleObject {
            role = role == null ? "" : role;
            object = object == null ? "" : object;
        }
    }

    @Configurable(name = "es.sequence_player.sequence", tips = "es.sequence_player.sequence.tips")
    @ESAssetRef(ESAssetKinds.SEQUENCE_ID)
    private AssetRef sequence = AssetRef.EMPTY;

    /** By role; built by hand in the Inspector ({@link #buildConfigurator}), from the sequence's roles. */
    @Persisted
    private List<RoleObject> roles = new ArrayList<>();

    /** What it is laid out from: an object of the scene by its id, {@link #SELF}, or empty for the scene's origin. */
    @Persisted
    private String origin = "";

    /** {@link #origin} for this body. */
    public static final String SELF = "self";

    /** Plays of its own accord once the scene's objects are in, once for this body; else only when asked. */
    @Configurable(name = "es.sequence_player.auto_play", tips = "es.sequence_player.auto_play.tips")
    @ScriptProperty(getter = "autoPlay", setter = "setAutoPlay")
    private boolean autoPlay = true;

    /** How many times it plays, one after another; 0 for for ever, until it is stopped. */
    @Configurable(name = "es.sequence_player.loops", tips = "es.sequence_player.loops.tips")
    @ConfigNumber(
            range = {0, 1000},
            type = ConfigNumber.Type.INTEGER)
    @ScriptProperty(getter = "loops", setter = "setLoops")
    private int loops = 1;

    /** Who looks through the sequence's cameras while it plays. */
    @Configurable(name = "es.sequence_player.viewers", tips = "es.sequence_player.viewers.tips")
    @ScriptProperty(getter = "viewers", setter = "setViewers")
    private Viewers viewers = Viewers.NEARBY;

    /** Blocks: how near a player has to be to look through its cameras, when the viewers are those nearby. */
    @Configurable(name = "es.sequence_player.radius", tips = "es.sequence_player.radius.tips")
    @ConfigNumber(
            range = {1f, 512f},
            wheel = 8f)
    @ScriptProperty(getter = "radius", setter = "setRadius")
    private float radius = 32f;

    @Nullable
    private transient SequencePlayer playing;

    /** Rounds played so far of {@link #loops}. */
    private transient int round;

    /** Played to its end with rounds to go: begun again on the next tick, not inside the playback's own tick. */
    private transient boolean again;

    /**
     * Inside {@code playback.start()}, where its first frame's events and its director's Begin Play are told before
     * what it starts is known: a stop asked for there waits for it.
     */
    private transient boolean starting;

    private transient boolean stopAsked;

    /** Whether it has decided, on the server, whether to play of its own accord. */
    private transient boolean begun;

    private transient int waited;

    /**
     * The placement the body came in with, kept once found: one released since is still read, while the level's table
     * no longer finds the body through it.
     */
    @Nullable
    private transient ScenePlacement placedBy;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void updateTick(float deltaSeconds) {
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        if (again) {
            again = false;
            SequencePlayer before = playing;
            if (startRound(level) == null && before != null) {
                // no round followed after all (its sequence or body gone): the one before was the last
                tell(stopped, new SequencePlayerEvents.Playback(this, before));
            }
        }
        if (begun) {
            return;
        }
        Entity host = hostEntity();
        if (host == null) {
            return;
        }
        // a scene's edit level or preview is the scene shown, not played: what plays there is the editor's
        boolean shown =
                level instanceof SandboxLevel sandbox && sandbox.purpose().frozen();
        if (!autoPlay || shown || host.getTags().contains(playedTag())) {
            begun = true;
            return;
        }
        // a scene put into a world brings its objects in over several ticks, and a simulation of one loads them as
        // their chunks load
        if (!ready(level, host) && ++waited < WAIT_TICKS) {
            return;
        }
        begun = true;
        host.addTag(playedTag());
        play();
    }

    @Override
    public void onDisable() {
        stop();
    }

    private String playedTag() {
        return PLAYED_TAG + id();
    }

    /**
     * The placement the body came in with; empty for a body no recorded placement put in — spawned by itself, or put
     * in keeping no record, whose objects nothing finds (said once, when it is asked to find some).
     */
    private Optional<ScenePlacement> placementOf(ServerLevel level, Entity host) {
        if (placedBy == null) {
            placedBy = ScenePlacements.of(level).placementOf(host).orElse(null);
            if (placedBy == null && (!roles.isEmpty() || parse(origin) != null)) {
                WarnOnce.warn(
                        "sequence-player-unplaced:" + host.getUUID(),
                        "{}'s sequence player names objects of a scene, but no recorded placement put it in: "
                                + "its roles go unplayed and it is laid out on itself",
                        host);
            }
        }
        return Optional.ofNullable(placedBy);
    }

    /** Every role's object in the level, or kept to be brought in, and the object it is laid out from there too. */
    private boolean ready(ServerLevel level, Entity host) {
        Optional<ScenePlacement> placement = placementOf(level, host);
        if (placement.isEmpty()) {
            return true;
        }
        for (RoleObject each : roles) {
            UUID object = parse(each.object());
            if (object != null
                    && placement.get().entity(level, object).isEmpty()
                    && placement.get().later().stream()
                            .noneMatch(kept -> kept.id().equals(object))) {
                return false;
            }
        }
        UUID from = parse(origin);
        return from == null
                || placement.get().anchors().stream()
                        .anyMatch(anchor -> anchor.id().equals(from))
                || placement.get().entity(level, from).isPresent();
    }

    /**
     * Plays the sequence from its start, laid out and cast as set, stopping what it played before. The rounds set
     * are played one after another.
     *
     * @return what plays; null with no sequence to play, on a client, or while it is being switched off or starting a
     *     round
     */
    @Nullable
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"cutscene", "cinematic", "sequence", "start"})
    public SequencePlayer play() {
        if (stopReason() != null || starting) {
            // a listener told of its stop starts nothing nobody would stop; one told of a round's first frame would
            // start a second playback under the one being started
            return null;
        }
        stop();
        if (playing != null) {
            return playing; // a listener told of the stop played it again: that is what plays
        }
        round = 0;
        return level() instanceof ServerLevel level ? startRound(level) : null;
    }

    /** Stops what it plays; it lets go of its bodies as a sequence stopped does. */
    @ScriptCallable(
            side = ScriptSide.AUTHORITY_ONLY,
            keywords = {"cutscene", "cinematic", "sequence"})
    public void stop() {
        if (starting) {
            stopAsked = true;
            return;
        }
        boolean betweenRounds = again;
        again = false;
        SequencePlayer was = playing;
        playing = null;
        if (was == null) {
            return;
        }
        if (!was.isFinished()) {
            was.stop();
        } else if (betweenRounds) {
            // the round before played out with another to follow, so its end went untold: nothing plays to stop
            tell(stopped, new SequencePlayerEvents.Playback(this, was));
        }
    }

    /** What it plays now: to pause, seek or ask about; null for nothing. */
    @Nullable
    @ScriptCallable(pure = true)
    public SequencePlayer getPlayback() {
        return playing == null || playing.isFinished() ? null : playing;
    }

    /** Whether it plays its sequence now; between two of its rounds too. */
    @ScriptCallable(pure = true)
    public boolean isPlaying() {
        return starting || again || getPlayback() != null;
    }

    @Nullable
    private SequencePlayer startRound(ServerLevel level) {
        Entity host = hostEntity();
        if (sequence.isEmpty() || host == null) {
            return null;
        }
        SequencePlayback playback = Sequences.play(level, sequence.ref());
        Optional<ScenePlacement> placement = placementOf(level, host);
        for (RoleObject each : roles) {
            Entity body = objectOf(level, placement, parse(each.object()), true);
            if (body != null && !each.role().isEmpty()) {
                playback.bind(each.role(), body);
            }
        }
        SequenceOrigin laidOut = originOf(level, placement, host);
        playback.origin(laidOut);
        if (viewers != Viewers.NOBODY) {
            for (ServerPlayer player : level.players()) {
                if (viewers == Viewers.LEVEL || player.position().closerThan(laidOut.position(), radius)) {
                    playback.viewer(player);
                }
            }
        }
        // what it plays is known once started; one stopped as it starts (its director's Begin Play) is told after
        SequencePlayer[] started = {null};
        playback.onEvent(
                event -> tell(said, new SequencePlayerEvents.Said(this, event.player(), event.name(), event.entity())));
        playback.onFinished(completed -> {
            if (completed && !isDestroyed()) {
                // counted when endless too: a round after the first is what reuses the first's origins
                if (round < Integer.MAX_VALUE) {
                    round++;
                }
                if (loops == 0 || round < loops) {
                    again = true;
                }
            }
            if (started[0] != null) {
                roundOver(started[0], completed);
            }
        });
        if (round > 0) {
            // round again from where the first round began, as the editor's preview loops: measured from where each
            // stands now, a step back would be a step further every round
            firstRound.forEach(playback::roleOrigin);
        }
        boolean first = round == 0;
        SequencePlayer begun;
        starting = true;
        try {
            begun = playback.start();
        } finally {
            starting = false;
        }
        boolean stopNow = stopAsked;
        stopAsked = false;
        playing = begun;
        if (first) {
            firstRound = ownOrigins(begun);
        }
        if (begun != null) {
            // over as it began, its end yet untold; one a Play listener ends is told its end as it ends
            boolean endedAsItBegan = begun.isFinished();
            boolean another = again;
            started[0] = begun;
            if (first) {
                tell(played, new SequencePlayerEvents.Playback(this, begun));
            }
            if (endedAsItBegan) {
                // a Play listener's stop between the rounds told its end already
                if (!another || again) {
                    roundOver(begun, begun.hasPlayedOut());
                }
            } else if (!begun.isFinished()) {
                begun.onPaused(
                        paused -> tell(paused ? pausedPlay : played, new SequencePlayerEvents.Playback(this, begun)));
                if (begun.isPaused()) {
                    tell(pausedPlay, new SequencePlayerEvents.Playback(this, begun));
                }
            }
        }
        // asked for as it started; a Play listener's play() since is the later word
        if (stopNow && playing == begun) {
            stop();
        }
        // a Play listener that played it again: that is what plays
        return playing != null && playing != begun ? playing : begun;
    }

    /** A round over: told as the whole playback's end unless another round follows it. */
    private void roundOver(SequencePlayer ended, boolean completed) {
        if (completed && again) {
            return;
        }
        SequencePlayerEvents.Playback over = new SequencePlayerEvents.Playback(this, ended);
        tell(stopped, over);
        if (completed) {
            tell(finished, over);
        }
    }

    // ---- events (doc 90 §7) ----

    private static <T> void tell(@Nullable MulticastDelegate<T> delegate, T payload) {
        if (delegate != null) {
            delegate.broadcast(payload);
        }
    }

    /** Hears it start its sequence, or what it plays let go on after a pause ({@link SequencePlayerEvents#ON_PLAY}). */
    public Subscription onPlay(Consumer<? super SequencePlayerEvents.Playback> listener) {
        if (played == null) {
            played = new MulticastDelegate<>();
        }
        return played.add(listener);
    }

    /** Hears what it plays held ({@link SequencePlayerEvents#ON_PAUSE}). */
    public Subscription onPause(Consumer<? super SequencePlayerEvents.Playback> listener) {
        if (pausedPlay == null) {
            pausedPlay = new MulticastDelegate<>();
        }
        return pausedPlay.add(listener);
    }

    /** Hears what it played end, stopped or played out ({@link SequencePlayerEvents#ON_STOP}). */
    public Subscription onStop(Consumer<? super SequencePlayerEvents.Playback> listener) {
        if (stopped == null) {
            stopped = new MulticastDelegate<>();
        }
        return stopped.add(listener);
    }

    /** Hears what it played played out, every round of it ({@link SequencePlayerEvents#ON_FINISHED}). */
    public Subscription onFinished(Consumer<? super SequencePlayerEvents.Playback> listener) {
        if (finished == null) {
            finished = new MulticastDelegate<>();
        }
        return finished.add(listener);
    }

    /** Hears what its sequence says from an event track ({@link SequencePlayerEvents#ON_EVENT}). */
    public Subscription onSequenceEvent(Consumer<? super SequencePlayerEvents.Said> listener) {
        if (said == null) {
            said = new MulticastDelegate<>();
        }
        return said.add(listener);
    }

    @Nullable
    private transient MulticastDelegate<SequencePlayerEvents.Playback> played;

    @Nullable
    private transient MulticastDelegate<SequencePlayerEvents.Playback> pausedPlay;

    @Nullable
    private transient MulticastDelegate<SequencePlayerEvents.Playback> stopped;

    @Nullable
    private transient MulticastDelegate<SequencePlayerEvents.Playback> finished;

    @Nullable
    private transient MulticastDelegate<SequencePlayerEvents.Said> said;

    /** Each role's own origin as the first round took it (doc 69 §34), by role name. */
    private transient Map<String, SequenceOrigin> firstRound = Map.of();

    private static Map<String, SequenceOrigin> ownOrigins(@Nullable SequencePlayer playing) {
        if (playing == null) {
            return Map.of();
        }
        Map<String, SequenceOrigin> own = new HashMap<>();
        playing.origins().forEach((id, origin) -> {
            SequenceBinding binding = playing.sequence().binding(id);
            if (binding != null) {
                own.put(binding.name(), origin);
            }
        });
        return own;
    }

    /**
     * The entity an object of the scene is now: through the placement the body came in with, an object kept for later
     * brought in when asked; else the entity of that id, as in the scene's own simulation and preview.
     */
    @Nullable
    private static Entity objectOf(
            ServerLevel level, Optional<ScenePlacement> placement, @Nullable UUID object, boolean bringIn) {
        if (object == null) {
            return null;
        }
        if (placement.isEmpty()) {
            return level.getEntity(object);
        }
        Optional<Entity> placed = placement.get().entity(level, object);
        if (placed.isPresent() || !bringIn) {
            return placed.orElse(null);
        }
        return placement.get().spawn(level, object).orElse(null);
    }

    /**
     * The scene's origin where it was put (what the sequence's editor laid it out at in the scene, by default), an
     * anchor or object of it, or this body; this body for anything not found, the scene's origin with no placement.
     */
    private SequenceOrigin originOf(ServerLevel level, Optional<ScenePlacement> placement, Entity host) {
        if (SELF.equals(origin)) {
            return SequenceOrigin.of(host);
        }
        UUID from = parse(origin);
        if (from == null) {
            return placement.map(this::asPreviewed).orElseGet(() -> SequenceOrigin.of(host));
        }
        if (placement.isPresent()) {
            for (ScenePlacement.Anchor anchor : placement.get().anchors()) {
                if (anchor.id().equals(from)) {
                    return SequenceOrigin.at(anchor.pos(), anchor.yaw());
                }
            }
        }
        Entity on = objectOf(level, placement, from, false);
        return SequenceOrigin.of(on != null ? on : host);
    }

    /**
     * Where the sequence's editor laid it out when previewing it in this scene (doc 69 §32), where the placement put
     * that: the scene's origin, an anchor of it, or a place in its numbers. The scene's origin for a sequence previewed
     * in another scene, or nowhere.
     */
    private SequenceOrigin asPreviewed(ScenePlacement placed) {
        SequenceOrigin sceneOrigin = SequenceOrigin.at(placed.sceneOrigin(), placed.sceneOriginYaw());
        Sequence played = Sequences.find(sequence.ref(), false);
        SequencePreviewScene preview = played == null ? SequencePreviewScene.NONE : played.preview();
        if (preview.isNone() || !placed.scene().equals(preview.sceneId())) {
            return sceneOrigin;
        }
        if (preview.anchor() != null) {
            for (ScenePlacement.Anchor anchor : placed.anchors()) {
                if (anchor.id().equals(preview.anchor())) {
                    return SequenceOrigin.at(anchor.pos(), anchor.yaw());
                }
            }
            return sceneOrigin;
        }
        // a place in the scene's numbers: measured as from the scene's origin, then where that was put
        Vector3f local = SequenceOrigin.at(Vec3.ZERO, 0f).fromLevel(preview.at());
        return SequenceOrigin.at(
                sceneOrigin.toLevel(local.x, local.y, local.z), placed.sceneOriginYaw() + preview.yaw());
    }

    @Nullable
    static UUID parse(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---- set by an editor, or by code ----

    public String sequenceRef() {
        return sequence.ref();
    }

    public void setSequenceRef(@Nullable String ref) {
        sequence = AssetRef.of(ref);
    }

    /** The object of the scene that plays {@code role}, by its id; null for none. */
    @Nullable
    public UUID roleObject(String role) {
        for (RoleObject each : roles) {
            if (each.role().equals(role)) {
                return parse(each.object());
            }
        }
        return null;
    }

    /** Has an object of the scene play {@code role}, or nobody for null. */
    public void setRoleObject(String role, @Nullable UUID object) {
        roles.removeIf(each -> each.role().equals(role));
        if (object != null) {
            roles.add(new RoleObject(role, object.toString()));
        }
    }

    public List<RoleObject> roles() {
        return List.copyOf(roles);
    }

    /** The object of the scene it is laid out from; null for the scene's origin or its own body. */
    @Nullable
    public UUID originObject() {
        return parse(origin);
    }

    /** Laid out on an object of the scene (an anchor, as a rule); null for at the scene's origin. */
    public void setOriginObject(@Nullable UUID object) {
        origin = object == null ? "" : object.toString();
    }

    /** Whether it is laid out on its own body. */
    public boolean originSelf() {
        return SELF.equals(origin);
    }

    public void setOriginSelf() {
        origin = SELF;
    }

    public boolean autoPlay() {
        return autoPlay;
    }

    public void setAutoPlay(boolean autoPlay) {
        this.autoPlay = autoPlay;
    }

    public int loops() {
        return loops;
    }

    public void setLoops(int loops) {
        this.loops = Math.max(0, loops);
    }

    public Viewers viewers() {
        return viewers;
    }

    public void setViewers(@Nullable Viewers viewers) {
        this.viewers = viewers == null ? Viewers.NEARBY : viewers;
    }

    public float radius() {
        return radius;
    }

    public void setRadius(float radius) {
        this.radius = Float.isFinite(radius) ? Math.max(1f, radius) : 32f;
    }

    // ---- Inspector ----

    /** The rows for who plays each role and where it is laid out; an editor's, installed by the client. */
    private static BiConsumer<SequencePlayerComponent, ConfiguratorGroup> rows = (player, group) -> {};

    public static void installRows(BiConsumer<SequencePlayerComponent, ConfiguratorGroup> built) {
        rows = built;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        super.buildConfigurator(father);
        rows.accept(this, father);
    }
}
