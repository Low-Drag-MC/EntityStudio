package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * <b>What every query shares</b>: how it filters and what it leaves out — Unreal's three filters
 * ({@code ByChannel} / {@code ByObjectType} / {@code ByProfile}) and {@code FCollisionQueryParams}
 * (doc 41 §5.1). See {@link Collision} for the three actions.
 *
 * <p>A query object can be kept and asked again; each answer is computed afresh.
 *
 * @param <Q> the concrete query, so the setters chain
 */
public abstract class CollisionQuery<Q extends CollisionQuery<Q>> {

    /** The three filters. */
    public enum Mode {
        /** Whoever answers this channel (and whom this query answers back). */
        CHANNEL,
        /** Whoever <i>is</i> one of these object types; responses are not asked. */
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
    protected final List<Entity> ignoredEntities = new ArrayList<>(1);
    protected final List<ColliderComponent> ignoredVolumes = new ArrayList<>(1);
    protected boolean ignoreBlocks;
    protected boolean ignoreTouches;
    protected boolean findInitialOverlaps = true;
    protected boolean world = true;
    protected boolean bodies = true;
    protected boolean volumes = true;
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
     * Whether an entity's body steps aside for its volumes (doc 41 §3.4, <b>precise first</b>) — on
     * by default. Off for a volume's own overlap events: Unreal's {@code UpdateOverlaps} meets every
     * component on its own ({@code PrimitiveComponent.cpp:4529–4540}), and a blade lighting up must
     * not take the body carrying it out of the trigger it stands in.
     */
    public Q preciseFirst(boolean preciseFirst) {
        this.preciseFirst = preciseFirst;
        return self();
    }

    /**
     * For a channel or profile query: meet only these object types, still asking responses as usual.
     * Ours — Unreal's filters are one or the other; an attack window that should only ever cut hurt
     * boxes needs both (doc 41 §7.3).
     */
    public Q onlyObjectTypes(String... objectTypes) {
        long mask = 0L;
        for (String type : objectTypes) {
            mask |= CollisionChannels.bit(type);
        }
        this.typeLimit = mask;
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
            result = (CollisionChannels.bit(objectType) & objectMask) != 0L ? ChannelResponse.BLOCK
                    : ChannelResponse.IGNORE;
        } else if (typeLimit != 0L && (CollisionChannels.bit(objectType) & typeLimit) == 0L) {
            result = ChannelResponse.IGNORE;
        } else {
            result = ChannelResponse.min(responses.get(channel), queryResponses.get(objectType));
        }
        if (result == ChannelResponse.BLOCK && ignoreBlocks
                || result == ChannelResponse.OVERLAP && ignoreTouches) {
            return ChannelResponse.IGNORE;
        }
        return result;
    }

    /** Whether an entity is left out by the ignore list or the filter. */
    protected boolean excluded(@Nullable Entity entity) {
        if (entity == null) {
            return false;
        }
        for (int i = 0; i < ignoredEntities.size(); i++) {
            if (ignoredEntities.get(i) == entity) {
                return true;
            }
        }
        return filter != null && !filter.test(entity);
    }

    /** Whether a volume takes part: not ignored, its entity not excluded, the entity switched on. */
    protected boolean volumeTakesPart(ColliderComponent volume) {
        if (ignoredVolumes.contains(volume)) {
            return false;
        }
        Entity host = volume.host();
        return !excluded(host) && (host == null || Body.enabled(host));
    }

    /**
     * The profile an entity's own box answers as, if the box takes part: not excluded, switched on, on
     * a profile that is on — and, for a channel or profile query, <b>precise first</b>: not if it has
     * a live volume this query would meet (doc 41 §3.4).
     */
    @Nullable
    protected CollisionProfile bodyProfile(Entity entity) {
        if (excluded(entity) || !Body.enabled(entity)) {
            return null;
        }
        CollisionProfile profile = Body.profileOf(entity);
        if (!profile.enabled().isOn()) {
            return null;
        }
        if (preciseFirst && mode != Mode.OBJECT_TYPES && Body.answersByVolumes(entity, channel, meetableTypes())) {
            return null;
        }
        return profile;
    }

    /** The object types this query does not ignore: its own table's, within the type limit. */
    protected long meetableTypes() {
        long types = queryResponses.anyMask();
        return typeLimit != 0L ? types & typeLimit : types;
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
}
