package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * What every query shares: how it filters and what it leaves out — Unreal's three filters ({@code ByChannel} /
 * {@code ByObjectType} / {@code ByProfile}) and {@code FCollisionQueryParams} (doc 41 §5.1). See {@link Collision} for
 * the three actions. A query object can be kept and asked again; each answer is computed afresh.
 *
 * @param <Q> the concrete query, so the setters chain
 */
public abstract class CollisionQuery<Q extends CollisionQuery<Q>> {

    /** The three filters. */
    public enum Mode {
        /** Whoever answers this channel (and whom this query answers back). */
        CHANNEL,
        /** Whoever is one of these object types; responses are not asked. */
        OBJECT_TYPES,
        /** As the channel filter, asking as a profile's object type with the profile's own table. */
        PROFILE
    }

    protected final Level level;
    protected Mode mode = Mode.CHANNEL;
    protected String channel = CollisionChannels.VISIBILITY_ID;
    /** What this query answers back to each object type — Unreal's {@code FCollisionResponseParams}, all Block by default. */
    protected ResponseTable queryResponses = ResponseTable.all(ChannelResponse.BLOCK);

    protected long objectMask;
    /** For a channel or profile query: the only object types it may meet, or 0 for any. */
    protected long typeLimit;
    /** Whether {@link #onlyObjectTypes} named any — a limit of 0 then is "none registered", not "any". */
    protected boolean typeLimited;

    protected final List<Entity> ignoredEntities = new ArrayList<>(1);
    protected final List<ColliderComponent> ignoredVolumes = new ArrayList<>(1);
    protected boolean ignoreBlocks;
    protected boolean ignoreTouches;
    protected boolean findInitialOverlaps = true;
    protected boolean world = true;
    protected boolean bodies = true;
    protected boolean volumes = true;
    protected boolean physicsBodies = true;
    protected boolean physicsBodiesBlock = true;
    protected boolean preciseFirst = true;

    @Nullable
    protected Predicate<Entity> filter;

    protected DrawDebugTrace debugType = DrawDebugTrace.NONE;
    protected float drawTime = DEFAULT_DRAW_TIME;
    protected int traceColor = DebugDraw.RED;
    protected int traceHitColor = DebugDraw.GREEN;

    @Nullable
    protected String traceTag;

    /** Unreal's default {@code DrawTime} on every Kismet trace. */
    public static final float DEFAULT_DRAW_TIME = 5f;

    protected CollisionQuery(Level level) {
        this.level = level;
    }

    @SuppressWarnings("unchecked")
    private Q self() {
        return (Q) this;
    }

    // ---- the filter: one of three ----

    /** Unreal's {@code ...ByChannel}: whoever does not ignore {@code channel}. */
    public Q byChannel(String channel) {
        this.mode = Mode.CHANNEL;
        this.channel = CollisionChannels.canonical(channel);
        this.queryResponses = ResponseTable.all(ChannelResponse.BLOCK);
        return self();
    }

    /** Unreal's {@code ...ByObjectType}: whoever is one of these types; every hit blocks. */
    public Q byObjectTypes(String... objectTypes) {
        this.mode = Mode.OBJECT_TYPES;
        long mask = 0L;
        for (String type : objectTypes) {
            mask |= CollisionChannels.bit(type);
        }
        this.objectMask = mask;
        return self();
    }

    /**
     * Unreal's {@code ...ByProfile}: asks as the profile's object type, answering back with its table.
     * A profile nothing registered finds nothing.
     */
    public Q byProfile(String profileId) {
        CollisionProfile profile = CollisionProfiles.get(profileId);
        return profile == null ? byChannel("") : byProfile(profile);
    }

    public Q byProfile(CollisionProfile profile) {
        this.mode = Mode.PROFILE;
        this.channel = CollisionChannels.canonical(profile.objectType());
        this.queryResponses = profile.responses();
        return self();
    }

    /** As {@link #byProfile(CollisionProfile)} with a volume's own current values. */
    public Q byVolume(ColliderComponent volume) {
        this.mode = Mode.PROFILE;
        this.channel = volume.objectType();
        this.queryResponses = volume.responses();
        return self();
    }

    // ---- the parameters: Unreal's FCollisionQueryParams ----

    /** Leaves these entities out entirely — their body and every volume they carry. */
    public Q ignore(Entity... entities) {
        for (Entity entity : entities) {
            if (entity != null) {
                ignoredEntities.add(entity);
            }
        }
        return self();
    }

    /** Leaves these volumes out. */
    public Q ignoreVolumes(ColliderComponent... volumes) {
        for (ColliderComponent volume : volumes) {
            if (volume != null) {
                ignoredVolumes.add(volume);
            }
        }
        return self();
    }

    /** Unreal's {@code bIgnoreBlocks}: only what overlaps. */
    public Q ignoreBlocks() {
        this.ignoreBlocks = true;
        return self();
    }

    /** Unreal's {@code bIgnoreTouches}: only what blocks. */
    public Q ignoreTouches() {
        this.ignoreTouches = true;
        return self();
    }

    /** Unreal's {@code bFindInitialOverlaps} — on by default. */
    public Q findInitialOverlaps(boolean find) {
        this.findInitialOverlaps = find;
        return self();
    }

    /** Whether blocks take part — on by default, as far as {@code es:world}'s responses allow. */
    public Q world(boolean world) {
        this.world = world;
        return self();
    }

    /** Whether entities' own boxes take part — on by default. Ours, not Unreal's: a way to ask about volumes only. */
    public Q bodies(boolean bodies) {
        this.bodies = bodies;
        return self();
    }

    /** Whether volumes take part — on by default. */
    public Q volumes(boolean volumes) {
        this.volumes = volumes;
        return self();
    }

    /**
     * Whether the rigid bodies of the level's physics take part — crates, on {@code es:physics_actor}'s table — on by
     * default, as Unreal's queries meet physics actors (doc 56 §19).
     */
    public Q physicsBodies(boolean physicsBodies) {
        this.physicsBodies = physicsBodies;
        return self();
    }

    /**
     * Whether a rigid body this query blocks on stops it — on by default. Off, it is met as an overlap and the query goes
     * on: an attack window's blade, which a crate stops only along its middle line, as a wall does (doc 41 §16.1 #7).
     */
    public Q physicsBodiesBlock(boolean block) {
        this.physicsBodiesBlock = block;
        return self();
    }

    /**
     * Whether an entity's body steps aside for its volumes (precise first, doc 41 §3.4) — on by default. Off for a
     * volume's own overlap events: Unreal's {@code UpdateOverlaps} meets every component on its own, and a blade
     * lighting up must not take the body carrying it out of the trigger it stands in.
     */
    public Q preciseFirst(boolean preciseFirst) {
        this.preciseFirst = preciseFirst;
        return self();
    }

    /**
     * For a channel or profile query: meet only these object types, still asking responses as usual; none
     * for any. Ours — Unreal's filters are one or the other; an attack window that should only ever cut hurt
     * boxes needs both (doc 41 §7.3). Types named and none of them registered meet nothing, as
     * {@link #byObjectTypes} does — a typo would otherwise lift the limit and cut everything.
     */
    public Q onlyObjectTypes(String... objectTypes) {
        long mask = 0L;
        for (String type : objectTypes) {
            mask |= CollisionChannels.bit(type);
        }
        this.typeLimit = mask;
        this.typeLimited = objectTypes.length > 0;
        return self();
    }

    /** One more test an entity must pass. Ours: Unreal only has ignore lists. */
    public Q filter(Predicate<Entity> filter) {
        this.filter = this.filter == null ? filter : this.filter.and(filter);
        return self();
    }

    // ---- drawing itself (CollisionDebug) ----

    /** Draws this query and what it met, for {@link #DEFAULT_DRAW_TIME} when timed — Unreal's {@code DrawDebugType}. */
    public Q debug(DrawDebugTrace type) {
        return debug(type, DEFAULT_DRAW_TIME);
    }

    /** As {@link #debug(DrawDebugTrace)}, with Unreal's red and green. */
    public Q debug(DrawDebugTrace type, float drawTime) {
        return debug(type, drawTime, DebugDraw.RED, DebugDraw.GREEN);
    }

    /**
     * Unreal's four debug parameters on a Kismet trace: how long, and the colour up to what blocked the
     * way ({@code TraceColor}) and after it ({@code TraceHitColor}). ARGB.
     */
    public Q debug(DrawDebugTrace type, float drawTime, int traceColor, int traceHitColor) {
        this.debugType = type == null ? DrawDebugTrace.NONE : type;
        this.drawTime = drawTime;
        this.traceColor = traceColor;
        this.traceHitColor = traceHitColor;
        return self();
    }

    /**
     * Unreal's {@code FCollisionQueryParams::TraceTag}: a name {@code /es collision tracetag <name>}
     * draws every query of, whatever its own {@code debug} says.
     */
    public Q tag(@Nullable String traceTag) {
        this.traceTag = traceTag;
        return self();
    }

    /** Tells {@code /es collision stats} this query scanned the level's entities for bodies. */
    protected void countBodyScan() {
        CollisionWorld world = CollisionWorld.existing(level);
        if (world != null) {
            world.countBodyScan();
        }
    }

    /** Whether asking this query draws anything — its own debug, or its tag switched on. */
    protected boolean drawsDebug() {
        return level != null && (debugType != DrawDebugTrace.NONE || CollisionDebug.drawsTag(traceTag));
    }

    // ---- what the concrete queries share ----

    /**
     * What this query and something of {@code objectType} with {@code responses} agree on — see
     * doc 41 §3.2 — after the ignore-blocks / ignore-touches parameters.
     */
    protected ChannelResponse agree(String objectType, ResponseTable responses) {
        ChannelResponse result;
        if (mode == Mode.OBJECT_TYPES) {
            result = (CollisionChannels.bit(objectType) & objectMask) != 0L
                    ? ChannelResponse.BLOCK
                    : ChannelResponse.IGNORE;
        } else if (typeLimit != 0L && (CollisionChannels.bit(objectType) & typeLimit) == 0L) {
            result = ChannelResponse.IGNORE;
        } else {
            result = ChannelResponse.min(responses.get(channel), queryResponses.get(objectType));
        }
        if (result == ChannelResponse.BLOCK && ignoreBlocks || result == ChannelResponse.OVERLAP && ignoreTouches) {
            return ChannelResponse.IGNORE;
        }
        return result;
    }

    /** Whether an entity is left out by the ignore list or the filter. */
    protected boolean excluded(@Nullable Entity entity) {
        if (entity == null) {
            return false;
        }
        // a vanilla part is its owner's body: a dragon's own swing leaves its head out
        Entity owner = Body.ownerOf(entity);
        for (int i = 0; i < ignoredEntities.size(); i++) {
            Entity ignored = ignoredEntities.get(i);
            if (ignored == entity || ignored == owner) {
                return true;
            }
        }
        return filter != null && !filter.test(entity);
    }

    /**
     * Whether a volume takes part: not ignored, its entity not excluded, switched on and alive — a body
     * dying is out of every query, as its box is ({@code Entity::isAlive} where bodies are gathered); its
     * hurt boxes used to go on taking a cleave's hits, its grabs and its radial damage through the fall.
     */
    protected boolean volumeTakesPart(ColliderComponent volume) {
        if (ignoredVolumes.contains(volume)) {
            return false;
        }
        Entity host = volume.host();
        return !excluded(host) && (host == null || Body.enabled(host) && host.isAlive());
    }

    /**
     * The profile an entity's own box answers as, if the box takes part: not excluded, switched on, on a profile that
     * is on, and, for a channel or profile query, precise first: not if this query would really meet one of its live
     * volumes (doc 41 §3.4).
     */
    @Nullable
    protected CollisionProfile bodyProfile(Entity entity) {
        if (excluded(entity) || !Body.enabled(entity)) {
            return null;
        }
        CollisionProfile profile = Body.profileOf(entity);
        if (!profile.enabled().hasQuery()) {
            return null;
        }
        if (preciseFirst && volumes && mode != Mode.OBJECT_TYPES && meetsAVolumeOf(entity)) {
            return null;
        }
        return profile;
    }

    /**
     * Whether this query would really meet one of {@code entity}'s live volumes — precise first's question,
     * asked of each volume as the query itself would ask it: not left out, not the one asking, and agreeing
     * on more than Ignore after this query's own parameters. Asked of the entity's channels alone, a query
     * that left the volumes out ({@code volumes(false)}, {@code ignoreVolumes}, {@code ignoreTouches}) or a
     * volume asking about its own body found neither the volumes nor the body.
     */
    private boolean meetsAVolumeOf(Entity entity) {
        List<ColliderComponent> live = Body.liveVolumes(entity);
        for (int i = 0; i < live.size(); i++) {
            ColliderComponent volume = live.get(i);
            if (volume != asker()
                    && !ignoredVolumes.contains(volume)
                    && agree(volume.objectType(), volume.responses()) != ChannelResponse.IGNORE) {
                return true;
            }
        }
        return false;
    }

    /** The volume asking this query, which never meets itself — null for a query no volume asks. */
    @Nullable
    protected ColliderComponent asker() {
        return null;
    }

    /**
     * Whether this query can meet nothing at all: a channel or profile nothing registered, no object
     * type, or only object types none of which is registered. Said here, before bodies and blocks are
     * asked: their tables answer an unknown name with their fallback, and a typo found every body on
     * {@code OverlapAll}.
     */
    protected boolean findsNothing() {
        if (mode == Mode.OBJECT_TYPES) {
            return objectMask == 0L;
        }
        return CollisionChannels.bit(channel) == 0L || typeLimited && typeLimit == 0L;
    }

    /** Whether a point is somewhere — a query at not-a-number or infinity meets nothing. */
    protected static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }

    /** The category the backend is asked as. */
    protected long backendCategory() {
        return mode == Mode.OBJECT_TYPES ? ~0L : CollisionChannels.bit(channel);
    }

    /** The object types the backend is asked for. */
    protected long backendMask() {
        if (mode == Mode.OBJECT_TYPES) {
            return objectMask;
        }
        return typeLimit != 0L ? typeLimit : CollisionChannels.mask(CollisionChannels.Kind.OBJECT);
    }

    /** What the level's blocks answer, or {@code IGNORE} when blocks are left out. */
    protected ChannelResponse worldResponse() {
        if (!world) {
            return ChannelResponse.IGNORE;
        }
        CollisionProfile blocks = CollisionProfiles.get(CollisionProfiles.WORLD);
        return blocks == null ? ChannelResponse.IGNORE : agree(CollisionChannels.WORLD_ID, blocks.responses());
    }

    /** What the level's rigid bodies answer, or {@code IGNORE} when they are left out. */
    protected ChannelResponse physicsBodyResponse() {
        if (!physicsBodies) {
            return ChannelResponse.IGNORE;
        }
        CollisionProfile actor = CollisionProfiles.get(CollisionProfiles.PHYSICS_ACTOR);
        ChannelResponse response = actor == null || !actor.enabled().hasQuery()
                ? ChannelResponse.IGNORE
                : agree(CollisionChannels.PHYSICS_BODY_ID, actor.responses());
        if (response == ChannelResponse.BLOCK && !physicsBodiesBlock) {
            return ignoreTouches ? ChannelResponse.IGNORE : ChannelResponse.OVERLAP;
        }
        return response;
    }

    /**
     * The object types the backend is asked for, rigid bodies and volumes each in only when they take part — nothing
     * when neither does.
     */
    protected long backendMaskAsked(ChannelResponse bodies) {
        long bodyBit = CollisionChannels.bit(CollisionChannels.PHYSICS_BODY_ID);
        long mask = backendMask();
        if (bodies == ChannelResponse.IGNORE) {
            mask &= ~bodyBit;
        }
        return volumes ? mask : mask & bodyBit;
    }
}
