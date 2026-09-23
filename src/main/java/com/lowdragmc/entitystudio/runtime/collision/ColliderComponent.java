package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>One query volume on a body</b> — doc 28's layer two, and the component an author actually
 * places.
 *
 * <p>What it is not: anything to do with walking. The body's one Minecraft box moves it and stops it
 * at terrain ({@code BodyShapeComponent}); a collider is never consulted for that, however many of
 * them there are and whatever shape they are. What it <i>is</i> is the thing an attack finds, a
 * trigger notices, and a trace stops at — Unreal's query-only shape components, which is exactly the
 * split {@code ECollisionEnabled::QueryOnly} names.
 *
 * <h2>Where it is</h2>
 *
 * <p><b>Wherever its object is.</b> A collider does not name a bone; it takes the world matrix of
 * the {@code ESObject} it is mounted on, plus its own offset. That is the whole binding, and it
 * covers both of doc 28 §5.4's cases without a switch: an object parented under the body follows
 * the body, and an object that <i>is</i> a joint of the rig follows the animation, because a joint
 * object already reads its matrix out of the pose ({@code ESTransform.localToWorld}).
 *
 * <h2>⚠️ A bone with no pose has no place to be</h2>
 *
 * <p>A joint object with nothing posing it falls back to its <b>reference pose</b> — a real matrix,
 * and completely wrong as a position. On a dedicated server that is the normal state: poses are
 * evaluated only while a montage plays, and only when the author asked for it
 * ({@code ServerPoseEvaluation}, default {@code NEVER}). Left in the world, such a collider is a
 * sword an arrow hits where the sword is not.
 *
 * <p>So a joint-mounted collider is <b>in the world only while its joint is being posed</b>, and out
 * of it otherwise. That is not a limitation being worked around — it is the same window Unreal
 * gets when it stops ticking a pose, and it lines up with the fact that a strike is decided inside
 * a montage window in the first place (doc 28 §5.4). An object-mounted collider has no such
 * condition and is always in.
 *
 * <p>⚠️ The consequence, written down so it is not filed as a bug later: a hurt box that swings with
 * an <i>idle</i> animation cannot exist on a server, because the server has no idle pose and is not
 * going to. Approximate one with an object-mounted volume — which is what Unreal does too, where the
 * collision body is routinely coarser than the thing being drawn.
 */
public class ColliderComponent extends ESComponent {

    public static final String TYPE = "collider";

    @Configurable(name = "es.collider.shape", tips = "es.collider.shape.tips", subConfigurable = true)
    protected final EsShape shape = new EsShape();

    /**
     * <b>Whether this volume is in the world at all</b> — Unreal's {@code SetCollisionEnabled}.
     *
     * <h2>⚠️⚠️ Two values, not Unreal's four, and that is on purpose</h2>
     *
     * <p>{@code ECollisionEnabled} has {@code NoCollision}, {@code QueryOnly}, {@code PhysicsOnly}
     * and {@code QueryAndPhysics}. The last two name <b>simulation</b> — a body that pushes and is
     * pushed — and this layer has none: a collider is query-only by construction, which is the split
     * this class's own header has said since it was written. Offering the other two would be two
     * settings that read like features and control nothing, which is worse than not having them.
     *
     * <p>So: on is {@code QueryOnly}, off is {@code NoCollision}.
     *
     * <p>⚠️ <b>On by default</b>, because that is what every collider did before this field existed
     * and an author who has just placed one expects it to be found. A volume that is off is invisible
     * to attacks, traces and overlaps alike — which looks exactly like a collider that is broken, so
     * it has to be something somebody asked for.
     *
     * <h2>⚠️⚠️⚠️ Not replicated, and Unreal's is not either</h2>
     *
     * <p>{@code UPrimitiveComponent} has <b>no {@code DOREPLIFETIME} at all</b> — neither
     * {@code ECollisionEnabled} nor {@code bGenerateOverlapEvents} travels. Collision state there is
     * <b>derived, not authoritative</b>: what flips it is a montage notify, an ability, a blueprint
     * — all of which happen on every machine anyway, so both sides reach the same answer without
     * anybody sending it.
     *
     * <p>The same holds here, and by the same mechanism: a script graph runs on <b>every</b> copy of
     * the entity ({@code ScriptComponent.runsHere} — "the server's, the driver's and every
     * watcher's"), and a montage plays on all of them. So {@code Set Collision Enabled} in an
     * ordinary graph path is already double-ended.
     *
     * <p>⚠️ <b>Which makes an authority gate around it an author's mistake, not a safety measure.</b>
     * Putting this call behind {@code Switch Has Authority} is the one way to make the two sides
     * disagree, and the symptom is a client that shows hits the server refuses — which reads as lag
     * rather than as a bug. It is the same trap Unreal has and for the same reason.
     *
     * <p>⚠️ A replicated flag was tried and taken back out: it works, and it costs every collider a
     * replication slot — in the component this project has the most instances of — to buy back a
     * guarantee the double-ended call site already gives.
     */
    @Configurable(name = "es.collider.collision_enabled", tips = "es.collider.collision_enabled.tips")
    protected boolean collisionEnabled = true;

    /**
     * <b>Whether this volume reports what walks into and out of it</b> — Unreal's
     * {@code bGenerateOverlapEvents}, and the thing that makes a trigger a trigger.
     *
     * <h2>⚠️⚠️ Off by default, where Unreal's is on</h2>
     *
     * <p>A deliberate inversion, and the reason is <b>not</b> that the backend cannot do it. Box3D
     * can: the binding ships {@code B3SensorEvents} with begin/end touch, our volumes are already
     * kinematic sensors ({@code Box3DBackend}: {@code SetType(KinematicBody)},
     * {@code SetIsSensor(true)}), and the pairs would fall out of one broadphase — exactly Unreal's
     * arrangement. We simply never {@code Step()} the world; it is used as a static query structure.
     *
     * <p>The reason is that <b>the half that costs is the half Box3D cannot give</b>. A pig, a
     * zombie, a villager carries no volume of ours, so it is not in that world at all — and in
     * Minecraft that is nearly everything a trigger will ever notice. So the expensive pass is the
     * sweep over ordinary entities below, which has to happen per volume per tick whatever the
     * backend does, and turning this on for every hurt box in the world would buy a feature almost
     * none of them use at exactly that price.
     *
     * <p>⚠️ Written down because the first version of this note said the backend had no contact
     * pairs, which was a claim about our own wrapper's method list rather than about Box3D.
     *
     * <p>⚠️ Both sides must opt in, as Unreal requires: this volume <i>and</i> whatever it is asking
     * about. That falls out of the query rather than being a second check — the target channel this
     * volume asks for still has to be one the other volume answers.
     */
    @Configurable(name = "es.collider.overlap_events", tips = "es.collider.overlap_events.tips")
    protected boolean generateOverlapEvents = false;

    /**
     * What this volume is watching for — the channel its overlap reporting asks about.
     *
     * <p>⚠️ Authorable rather than "everything", because "what counts as walking into me" is the
     * whole of what a trigger is: a pressure plate watches bodies, a parry window watches incoming
     * blades. An {@code any} would make every trigger also fire on the arrows, the particles' hit
     * boxes and the other trigger next to it.
     */
    @Configurable(name = "es.collider.overlap_target", tips = "es.collider.overlap_target.tips")
    protected ChannelName overlapTarget = ChannelName.of(CollisionChannels.HURT_ID);

    /**
     * What this volume overlapped on the last tick it looked — the set the next one is diffed
     * against.
     *
     * <p>⚠️ <b>The entities, not their ids.</b> An end has to be reportable for a body that was
     * removed between two ticks, and an id that no longer resolves would make that end either
     * silent or null-handed — which is a graph that counts what is inside it and drifts up for ever.
     */
    private final List<net.minecraft.world.entity.Entity> overlapping = new ArrayList<>(0);

    /**
     * What this volume <b>is</b> — one channel, the way an Unreal object has one {@code ObjectType}.
     *
     * <p>Not a set. "This is a hurt volume" is a statement about the volume; "what may find it" is
     * the response table below, and keeping them apart is what lets one side of a pair block while
     * the other only wants telling.
     */
    @Configurable(name = "es.collider.channel", tips = "es.collider.channel.tips")
    protected ChannelName channel = ChannelName.of(CollisionChannels.HURT_ID);

    /**
     * What this volume does about a channel nothing below mentions.
     *
     * <p>{@link ChannelResponse#OVERLAP} rather than {@code IGNORE}, deliberately: a collider that
     * an author has just placed and not yet configured should be findable. One that is invisible to
     * everything looks exactly like a collider that is not working, and the first thing anybody
     * would do about it is start suspecting this code.
     */
    @Configurable(name = "es.collider.default_response", tips = "es.collider.default_response.tips")
    protected ChannelResponse defaultResponse = ChannelResponse.OVERLAP;

    /** The channels this volume answers differently — Unreal's response grid, minus the rows nobody changed. */
    @Configurable(name = "es.collider.responses", tips = "es.collider.responses.tips")
    @com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList(
            configuratorMethod = "responseRow", addDefaultMethod = "newResponse")
    protected final List<ChannelRule> responses = new ArrayList<>();

    /**
     * One row: a dropdown of the <b>registered</b> channels, and that row's response underneath.
     *
     * <p>A selector rather than a text field, so a row cannot name a channel that does not exist —
     * which would be a rule that silently does nothing, indistinguishable from a rule that is not
     * working. The same shape {@code InputActionDef} uses for its triggers.
     */
    private com.lowdragmc.lowdraglib2.configurator.ui.Configurator responseRow(
            java.util.function.Supplier<ChannelRule> getter,
            java.util.function.Consumer<ChannelRule> setter) {
        List<String> ids = CollisionChannels.ids();
        String fallback = ids.isEmpty() ? "" : ids.get(0);
        return new com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator<>(
                "es.collider.rule_channel",
                () -> {
                    ChannelRule current = getter.get();
                    return current == null ? fallback : current.channel;
                },
                chosen -> {
                    ChannelRule current = getter.get();
                    if (current == null) {
                        setter.accept(new ChannelRule(chosen, ChannelResponse.OVERLAP));
                    } else {
                        // ⚠️ The row is edited, not replaced: unlike an input trigger, where a
                        // different kind is a different object, the response a row already carries
                        // means exactly the same thing against a different channel
                        current.channel = chosen;
                        setter.accept(current);
                    }
                },
                fallback, true, ids, id -> id,
                (chosen, rows) -> {
                    ChannelRule current = getter.get();
                    if (current != null) {
                        com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser
                                .createConfigurators(rows, current);
                    }
                });
    }

    /** What the {@code +} button adds: the first registered channel, overlapping. */
    private ChannelRule newResponse() {
        List<String> ids = CollisionChannels.ids();
        return new ChannelRule(ids.isEmpty() ? CollisionChannels.ATTACK_ID : ids.get(0),
                ChannelResponse.OVERLAP);
    }

    /**
     * Where the shape sits relative to its object, in blocks.
     *
     * <p>Needed rather than tidy: a joint's origin is at the joint, so a capsule down a forearm is
     * centred half its length away from the bone it belongs to. Unreal has the same offset for the
     * same reason — its shape components are scene components with their own relative transform.
     */
    @Configurable(name = "es.collider.offset", tips = "es.collider.offset.tips")
    protected Vector3f offset = new Vector3f();

    /**
     * The shape's own turn relative to its object, in degrees.
     *
     * <p>⚠️ Euler and stored as Euler. Round-tripping a quaternion back to angles for an editor field
     * and forward again does not give back what was typed, and this project has watched authored
     * values drift that way once already.
     */
    @Configurable(name = "es.collider.rotation", tips = "es.collider.rotation.tips")
    protected Vector3f rotation = new Vector3f();

    /**
     * Whether this volume also gets a {@link ColliderPartEntity} — a second hittable box on the
     * body, in the level's own entity scan.
     *
     * <p>⚠️ <b>Off, and it is not the way to be hittable.</b> Everything <i>aimed</i> already finds
     * this volume at its true shape ({@code ProjectileUtilMixin}), and nothing about this flag
     * changes that. What it adds is the one thing a hook of ours cannot: being visible to
     * <b>somebody else's</b> code — an explosion, another mod's area attack — which finds its
     * targets with {@code level.getEntities(box)} and will never call us.
     *
     * <p>Off by default because it is not free. The level scans every part it holds, linearly, on
     * every one of those calls, and the box is an axis-aligned approximation of the real volume. A
     * handful per body is the intended scale, not one per collider.
     */
    @Configurable(name = "es.collider.expose_part", tips = "es.collider.expose_part.tips")
    protected boolean exposePartEntity = false;

    @Override
    public String type() {
        return TYPE;
    }

    // ---- the masks, derived from the table ----

    /** The bit this volume occupies — what a query is looking for when it wants this kind of thing. */
    public long channelBit() {
        return channel.bit();
    }

    /** This volume's response to one channel: its own row, or the default. */
    public ChannelResponse responseTo(String otherChannel) {
        for (ChannelRule rule : responses) {
            if (rule.channel.equals(otherChannel)) {
                return rule.response;
            }
        }
        return defaultResponse;
    }

    /**
     * Every channel this volume can be found by at all — the mask the backend filters on.
     *
     * <p>Both {@code OVERLAP} and {@code BLOCK} are in it: the broad phase's job is to decide
     * whether a pair is worth looking at, and the difference between "tell me" and "stop me" is a
     * decision about a hit that has already been found.
     */
    public long queryMask() {
        long mask = 0L;
        for (String id : CollisionChannels.ids()) {
            if (responseTo(id) != ChannelResponse.IGNORE) {
                mask |= CollisionChannels.bit(id);
            }
        }
        return mask;
    }

    /**
     * Whether Minecraft's own aiming can find this volume — an arrow, a snowball, the crosshair.
     *
     * <p>This is the field that used to be a boolean called {@code exposeToVanilla}. It is a row of
     * the response table instead: {@code es:vanilla_hit} ignored means invisible to vanilla, and
     * anything else means visible. No new concept, and it composes — a volume can be found by our
     * scripts and not by arrows, or the reverse, without a flag per combination.
     */
    public boolean visibleToVanillaHits() {
        return responseTo(CollisionChannels.VANILLA_HIT_ID) != ChannelResponse.IGNORE;
    }

    /** The subset of {@link #queryMask()} that stops a cast rather than merely being reported. */
    public long blockMask() {
        long mask = 0L;
        for (String id : CollisionChannels.ids()) {
            if (responseTo(id) == ChannelResponse.BLOCK) {
                mask |= CollisionChannels.bit(id);
            }
        }
        return mask;
    }

    /** Whether this volume reports what walks in and out — see {@link #generateOverlapEvents}. */
    public boolean isGeneratingOverlapEvents() {
        return generateOverlapEvents;
    }

    /**
     * Turns overlap reporting on or off — Unreal's {@code SetGenerateOverlapEvents}.
     *
     * <p>⚠️ Turning it <b>off ends every overlap this volume was holding</b>, which is Unreal's rule
     * and the one that is easy to miss: a listener that heard a begin and never the matching end
     * would count a body as inside for the rest of the game.
     */
    public void setGenerateOverlapEvents(boolean value) {
        if (generateOverlapEvents == value) {
            return;
        }
        generateOverlapEvents = value;
        if (!value) {
            endAllOverlaps();
        }
    }

    /** What this volume is currently overlapping — live, and only meaningful while it reports. */
    public List<net.minecraft.world.entity.Entity> overlapping() {
        return java.util.Collections.unmodifiableList(overlapping);
    }

    /** Whether the author has this volume switched on — see {@link #collisionEnabled}. */
    public boolean isCollisionEnabled() {
        return collisionEnabled;
    }

    /**
     * Turns this volume on or off — Unreal's {@code SetCollisionEnabled}.
     *
     * <p>⚠️ Takes effect on the next sync rather than reaching into the native volume here: the
     * transform and the enabled bit are written together by {@link #writeTransform}, and setting one
     * of them from outside that would leave a volume enabled at a position nobody recomputed.
     * Callers that need it to be true <i>now</i> — a query about to run — already call
     * {@link #syncNow()}, which is the same pull the queries do for the position.
     */
    public void setCollisionEnabled(boolean value) {
        if (collisionEnabled == value) {
            return;
        }
        collisionEnabled = value;
        if (volume != null && !value) {
            // ⚠️ Off takes effect at once, on does not. Turning it off has to be immediate or an
            // attack already sweeping this tick still finds it; turning it on needs a transform,
            // which only writeTransform can work out.
            volume.setEnabled(false);
            inWorld = false;
        }
    }

    /** The shape itself, to be edited in place — the component owns it and never swaps it. */
    public EsShape shape() {
        return shape;
    }

    /**
     * <b>Where the shape sits relative to its object, in blocks</b>, to be edited in place.
     *
     * <p>⚠️ The same units as {@link #shape()}'s radius and half-extents, and saying so is the point:
     * before the import scale was baked into the assets, this was in the model's own units while the
     * shape was in blocks, so on an imported rig the two fields of one component meant numbers 79
     * apart. {@code PrefabFile}'s migration is what put them back together.
     */
    public Vector3f offset() {
        return offset;
    }

    /** The shape's turn relative to its object in degrees, to be edited in place. */
    public Vector3f rotationDegrees() {
        return rotation;
    }

    /** The offset only: the shape's own numbers were already in blocks. See {@link #offset()}. */
    @Override
    public void scaleAuthoredOffsets(float factor) {
        offset.mul(factor);
    }

    /**
     * The channel's id. ⚠️ A {@code String} on purpose, though the field is a {@link ChannelName}:
     * the type exists so the <b>Inspector</b> draws a dropdown, and every reader here — a query, a
     * mask, an attack window picking which volumes to swing — means the id. One conversion, at the
     * edge, rather than a type nobody downstream asked for.
     */
    public String channel() {
        return channel.id();
    }

    public void setChannel(String channel) {
        this.channel = ChannelName.of(channel);
    }

    /** See {@link #exposePartEntity} — off is the right answer for almost every volume. */
    public void setExposePartEntity(boolean expose) {
        this.exposePartEntity = expose;
    }

    public void setDefaultResponse(ChannelResponse response) {
        this.defaultResponse = response;
    }

    /** Adds or replaces one row of the response table. */
    public void setResponse(String otherChannel, ChannelResponse response) {
        for (ChannelRule rule : responses) {
            if (rule.channel.equals(otherChannel)) {
                rule.response = response;
                return;
            }
        }
        responses.add(new ChannelRule(otherChannel, response));
    }

    // ---- being in a world ----

    /** Null until this collider has a body to be part of and a level to be in. */
    @Nullable
    private transient CollisionWorld.Volume volume;
    /** The level {@link #volume} belongs to, so a body that changed dimension is rebuilt rather than lost. */
    @Nullable
    private transient Level registeredIn;
    /** The filter {@link #volume} was made with — see the note in {@link #updateTick}. */
    private transient long registeredChannel;
    private transient long registeredMask;
    /** The world's origin generation this volume was placed in — see {@link CollisionWorld#generation()}. */
    private transient int registeredGeneration = -1;
    /** What was last written to the backend, so a volume that has not moved costs no native call. */
    private final transient Matrix4f world = new Matrix4f();
    private final transient Vector3f position = new Vector3f();
    private final transient Quaternionf orientation = new Quaternionf();
    private final transient Matrix4f local = new Matrix4f();

    /**
     * Follows the object, every tick, on both sides. This is the placement everything else agrees
     * with: the server has no other, and a client that predicted against a different one would be
     * predicting a shape the server never had.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        if (level == null) {
            release();
            return;
        }
        ensureVolume(level);
        writeTransform(1f);
        syncPart(level);
        updateOverlaps(level);
    }

    /**
     * <b>Who is in this volume now, and who stopped being</b> — Unreal's {@code UpdateOverlaps}.
     *
     * <p>⚠️⚠️ <b>The else branch is the part that is easy to leave out and the part that matters.</b>
     * Unreal says it in a comment on that exact line — <i>"End all overlaps that exist, in case
     * GetGenerateOverlapEvents() was true last tick (i.e. was just turned off)"</i>. Without it a
     * volume that is switched off, loses its pose, or has its events turned off leaves everything it
     * was touching believing it still is, for ever. A graph that opened a door on begin and closes
     * it on end would leave the door open.
     */
    private void updateOverlaps(Level level) {
        boolean live = generateOverlapEvents && collisionEnabled && inWorld;
        if (!live) {
            endAllOverlaps();
            return;
        }
        net.minecraft.world.phys.Vec3 at = worldPositionAbsolute();
        List<net.minecraft.world.entity.Entity> now = new ArrayList<>(
                CollisionQueries.overlap(level, shape, at, worldRotation(),
                        channel(), overlapTarget.id(), host()));
        // ⚠️⚠️⚠️ And everything that declares no volumes of ours, which is almost everything in a
        // Minecraft world: a pig has no hurt box, it has a bounding box. Without this a trigger
        // notices only other authored characters, which is a trigger that looks broken the first
        // time anybody walks a cow into it — the same split PlainBodies exists for on the hit path
        // and the same one Overlap Sphere was missing when it shipped.
        //
        // ⚠️ Unconditional, where an attack window has a hitPlainBodies switch. An attack can
        // legitimately want to ignore them (a spell that only touches its own kind); a volume asked
        // "what is inside you" that left out most of the world is answering a different question.
        var plain = new ArrayList<com.lowdragmc.entitystudio.runtime.combat.PlainBodies.PlainHit>();
        com.lowdragmc.entitystudio.runtime.combat.PlainBodies.sweep(level, host(), shape,
                at.x, at.y, at.z, at.x, at.y, at.z, overlapTarget.id(), null, plain);
        for (var hit : plain) {
            if (hit.entity() != null && !now.contains(hit.entity())) {
                now.add(hit.entity());
            }
        }
        // ⚠️ Ends before begins, which is Unreal's order too: a body that left one volume and
        // entered another on the same tick must not be seen as inside both at once by a graph that
        // keeps a count.
        for (int i = overlapping.size() - 1; i >= 0; i--) {
            net.minecraft.world.entity.Entity was = overlapping.get(i);
            if (!now.contains(was)) {
                overlapping.remove(i);
                CollisionEvents.publishEnd(this, was);
            }
        }
        for (net.minecraft.world.entity.Entity entity : now) {
            if (entity != null && !overlapping.contains(entity)) {
                overlapping.add(entity);
                CollisionEvents.publishBegin(this, entity);
            }
        }
    }

    /**
     * Ends every overlap this volume is holding — because it went out of the world, was switched
     * off, stopped reporting, or is being released.
     */
    private void endAllOverlaps() {
        if (overlapping.isEmpty()) {
            return;
        }
        // ⚠️ Drained into a copy first: an end handler may switch this very collider, and a graph
        // reaching back into the list being iterated is the shape three other listeners in this
        // project were fixed for.
        List<net.minecraft.world.entity.Entity> ending = new ArrayList<>(overlapping);
        overlapping.clear();
        for (net.minecraft.world.entity.Entity entity : ending) {
            CollisionEvents.publishEnd(this, entity);
        }
    }


    /**
     * <b>Moves the volume to where the body is being drawn</b> — the client only; a dedicated
     * server never calls this.
     *
     * <p>Not a replacement for {@link #updateTick} and deliberately not: below twenty frames a
     * second a tick can contain no frame at all, so the tick is the floor. What this adds is that
     * between two ticks the volume follows the pose the client is actually evaluating (which it does
     * per frame) and the position the body is actually drawn at — so a debug wireframe sits on the
     * model rather than three frames behind it, and a client-side check agrees with what the player
     * can see.
     *
     * <p>A frame's placement is interpolated and is nobody's authority. Anything that needs the
     * authoritative one asks {@link #syncNow()}, which recomputes at the tick.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        if (volume != null) {
            writeTransform(FrameTime.partialTicks());
        }
    }

    /**
     * <b>Puts this volume where it belongs right now</b>, before somebody asks it a question.
     *
     * <p>⚠️ Why a query has to pull rather than trust the tick order: a collider ticks <i>after</i>
     * the animation that moves it ({@code TickOrder.COLLISION} = 200), and the things that ask it
     * questions run earlier — a script component ticks at {@code DEFAULT} = 0, and an attack notify
     * fires from inside the animation update itself. Both are before 200, so without this every
     * query would be answered against <b>last tick's</b> volume: a hurt box permanently one tick
     * behind the blade, which nobody notices standing still and everybody feels in a fight.
     *
     * <p>⚠️ <b>Unconditional, rather than skipped when this tick already placed it.</b> Keying that
     * on {@code level.getGameTime()} was the obvious version and it is a trap: a test that drives
     * ticks by hand does not advance game time, so the guard would make this a no-op there and the
     * component would behave differently under test than in the game — this project's own list of
     * ways to be green without testing anything. Recomputing is three matrix multiplies and one
     * native write, which is not worth a stamp that can lie.
     */
    public void syncNow() {
        Level level = level();
        if (level == null) {
            return;
        }
        ensureVolume(level);
        writeTransform(1f);
    }

    /**
     * Makes sure there is a volume, and that its filter is the one the component currently says.
     *
     * <p>⚠️ The filter is fixed when the volume is made, so a change to either half of it has to
     * remake the volume. Without this, editing the response table in the Inspector — or a script
     * switching a hurt box off a channel — changes the numbers this component reports and nothing
     * about what the world actually finds. Recreation only happens on a change, so a collider
     * nobody is editing costs the two comparisons below.
     */
    private void ensureVolume(Level level) {
        long wantChannel = channelBit();
        long wantMask = queryMask();
        // ⚠️ Before the comparison, not after it, and this is the second version of the method. The
        // first asked "has anything changed" first and only consulted the world if something had —
        // which made the generation test below unreachable (any state that got to it had already
        // failed an identical, weaker test) and meant a settled collider never told the world where
        // its body is. Both halves matter: the origin is what a far-away body needs moved, and the
        // generation is how a volume finds out it happened.
        CollisionWorld world = CollisionWorld.of(level);
        Entity host = host();
        if (host != null) {
            world.anchorNear(host.getX(), host.getY(), host.getZ());
        }
        float wantScale = worldScale();
        // ⚠️ A relative comparison, and it is a rebuild rather than a resize because a physics shape
        // is built once from its dimensions. A thousandth is far below what anybody can see and far
        // above the wobble in a matrix that is recomposed every frame — compared exactly, a body
        // whose scale ends in a float's last bit would rebuild its volume for ever.
        boolean sameScale = registeredScale > 0f
                && Math.abs(wantScale - registeredScale) <= registeredScale * 1.0E-3f;
        if (volume != null && registeredIn == level && registeredGeneration == world.generation()
                && registeredChannel == wantChannel && registeredMask == wantMask && sameScale) {
            return;
        }
        release();
        if (wantChannel == 0L) {
            // an asset naming a channel nothing registered: inert, and said once rather than every
            // tick. Zero would match nothing anyway; this is so somebody can find out why
            WarnOnce.warn("collider-channel-" + channel,
                    "[es] collider names channel '{}', which nothing registered — it will never "
                            + "be found. Registered: {}", channel, CollisionChannels.ids());
            return;
        }
        volume = world.add(scaledShape(wantScale), wantChannel, wantMask, this);
        registeredIn = level;
        registeredChannel = wantChannel;
        registeredMask = wantMask;
        registeredGeneration = world.generation();
        registeredScale = wantScale;
    }

    /**
     * <b>How much bigger this volume is than the numbers on it</b> — the uniform scale standing
     * between the object and the level.
     *
     * <p>The object's own chain ({@code localToWorld}, which is where a scaled bone or a scaled rig
     * shows up) times whatever the mount adds ({@code PrefabInstance.hostScale}, normally 1 — see
     * {@code ESMountFlags.FIT_HOST}).
     *
     * <p>⚠️ Uniform, because a physics shape is: Box3D has a sphere and a capsule, not an ellipsoid.
     * A non-uniformly scaled object gets its largest axis, which is what Unity does with a
     * {@code SphereCollider} and its {@code lossyScale} and for the same reason.
     */
    public float worldScale() {
        ESObject owner = owner();
        if (owner == null) {
            return 1f;
        }
        float chain = uniformScale(owner.transform().localToWorld());
        PrefabInstance tree = tree();
        return chain * (tree == null ? 1f : tree.hostScale());
    }

    /** The authored shape at that scale, or the authored shape itself when there is no scaling. */
    private EsShape scaledShape(float scale) {
        if (Math.abs(scale - 1f) < 1.0E-4f) {
            return shape;
        }
        return shape.scaled(scale, new EsShape());
    }

    /**
     * <b>The shape as it is in the world right now</b> — the authored one at {@link #worldScale()},
     * written into {@code dest}. What a query that swings this volume hands the backend: the same
     * size the volume itself was built at, or a sword on a scaled rig would be found at one size
     * and swung at another.
     */
    public EsShape worldShape(EsShape dest) {
        return shape.scaled(worldScale(), dest);
    }

    /** The largest axis of a matrix's scale — see {@link #worldScale()} for why the largest. */
    public static float uniformScale(org.joml.Matrix4f matrix) {
        float x = (float) Math.sqrt(matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01()
                + matrix.m02() * matrix.m02());
        float y = (float) Math.sqrt(matrix.m10() * matrix.m10() + matrix.m11() * matrix.m11()
                + matrix.m12() * matrix.m12());
        float z = (float) Math.sqrt(matrix.m20() * matrix.m20() + matrix.m21() * matrix.m21()
                + matrix.m22() * matrix.m22());
        float largest = Math.max(x, Math.max(y, z));
        return Float.isFinite(largest) && largest > 1.0E-4f ? largest : 1f;
    }

    private transient float registeredScale;

    /** Computes this collider's place and writes it, or takes the volume out of the world. */
    private void writeTransform(float partialTicks) {
        if (volume == null) {
            inWorld = false;
            return;
        }
        // ⚠️ The author's switch is asked FIRST and separately from every reason below it. "Turned
        // off" and "has nowhere honest to be this tick" are different facts about the same volume,
        // and folding them into one flag would mean a collider that came back into a pose silently
        // turning itself on again.
        if (!collisionEnabled) {
            volume.setEnabled(false);
            inWorld = false;
            return;
        }
        if (!placeInWorld(world, partialTicks)) {
            volume.setEnabled(false);
            inWorld = false;
            return;
        }
        world.getTranslation(position);
        // ⚠️ getUnnormalizedRotation + normalize, NOT getNormalizedRotation. The latter is only
        // correct for a matrix whose upper 3×3 is already orthonormal, and this one is not: an
        // imported model carries a scale, so the composed matrix is scaled and the quaternion comes
        // out longer than one. Box3D checks — b3IsValidQuat — and asserts on every write, which is a
        // log line only because the assert callback is installed and would otherwise be an abort.
        world.getUnnormalizedRotation(orientation);
        if (orientation.lengthSquared() > 1.0E-12f) {
            orientation.normalize();
        }
        if (!finite(position) || !finite(orientation)) {
            // ⚠️ A degenerate matrix — a zero scale somewhere up the chain, or a pose read while a
            // worker was still writing it — makes getNormalizedRotation produce NaN, and native code
            // handed a NaN quaternion asserts and would abort the process if the assert callback
            // were not installed. "I cannot say where this is" is the same answer as an unposed
            // joint, so it gets the same treatment rather than a guess.
            WarnOnce.warn("collider-nan", "[es] a collider's transform came out not-a-number and "
                    + "the volume was taken out of the world for this frame");
            volume.setEnabled(false);
            inWorld = false;
            return;
        }
        volume.setTransform(position, orientation);
        volume.setEnabled(true);
        inWorld = true;
    }

    /** The part standing for this volume in the level's entity scan, or null — see {@link #exposePartEntity}. */
    @Nullable
    private transient ColliderPartEntity part;

    /**
     * Keeps the part in step with the flag, the shape and the place.
     *
     * <p>⚠️ Taken away as soon as the volume leaves the world, not merely moved. A part left behind
     * while its bone has no pose is a box an explosion damages the body through, sitting wherever it
     * was last valid — which is the same lie the volume itself is kept out of the world to avoid,
     * and this is the only other thing that could tell it.
     */
    private void syncPart(Level level) {
        Entity host = host();
        boolean wanted = exposePartEntity && isActive() && inWorld && host != null;
        if (!wanted) {
            dropPart();
            return;
        }
        if (part == null) {
            part = new ColliderPartEntity(host, this);
            ColliderPartEntity.register(level, part);
        }
        part.refreshSize();
        part.follow();
    }

    private void dropPart() {
        if (part != null) {
            ColliderPartEntity.unregister(registeredIn != null ? registeredIn : level(), part);
            part = null;
        }
    }

    private static boolean finite(Vector3f v) {
        return Float.isFinite(v.x) && Float.isFinite(v.y) && Float.isFinite(v.z);
    }

    private static boolean finite(Quaternionf q) {
        return Float.isFinite(q.x) && Float.isFinite(q.y)
                && Float.isFinite(q.z) && Float.isFinite(q.w);
    }

    /**
     * This collider's matrix in level space, or false when it has nowhere honest to be.
     *
     * <p>False is the joint-with-no-pose case and nothing else — see the class note. It is asked
     * before every write rather than cached, because "is this bone being posed" changes on the tick
     * a montage starts and ends, which is precisely when a hit matters.
     */
    private boolean placeInWorld(Matrix4f dest, float partialTicks) {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (owner == null || tree == null || tree.host() == null) {
            return false;
        }
        if (owner.transform().isBoundToJoint() && !owner.transform().isDrivenByPose()) {
            return false;   // a reference pose is a matrix, not a place
        }
        // ⚠️ Measured from the world's origin, not from the level's zero. This is the one place a
        // double world position would otherwise become a float one, and a float's resolution is
        // relative to its magnitude — a whole block, eleven million out. A collider is smaller than
        // a block, so that error is bigger than the thing being placed. See CollisionWorld.originX.
        CollisionWorld collisionWorld = registeredIn == null ? null
                : CollisionWorld.existing(registeredIn);
        double ox = collisionWorld == null ? 0 : collisionWorld.originX();
        double oy = collisionWorld == null ? 0 : collisionWorld.originY();
        double oz = collisionWorld == null ? 0 : collisionWorld.originZ();
        // ⚠️ 1 from the tick path, and only the frame path passes anything else — see updateFrame.
        // Both sides have to agree on where this volume was, and a server has no partial ticks.
        // ⚠️ The object's WHOLE transform, scale included — so a scaled object scales its volume, the
        // way a Unity collider follows its Transform's lossy scale and a UE collision component
        // follows its world scale. The scale reaches the shape's own size through
        // {@link #worldScale()}, which is what the volume is built at; applying it to the offset here
        // and not to the radius there is the one combination that is wrong, and was this method's
        // bug for a while — a volume whose centre moved with the object and whose size did not.
        tree.hostToWorld(dest, partialTicks, ox, oy, oz).mul(owner.transform().localToWorld());
        // YXZ, the order the rest of this project turns things in
        localTurn.identity()
                .rotateY((float) Math.toRadians(rotation.y))
                .rotateX((float) Math.toRadians(rotation.x))
                .rotateZ((float) Math.toRadians(rotation.z));
        local.translationRotateScale(offset.x, offset.y, offset.z,
                localTurn.x, localTurn.y, localTurn.z, localTurn.w, 1f, 1f, 1f);
        dest.mul(local);
        return true;
    }

    private final transient Quaternionf localTurn = new Quaternionf();

    /**
     * Whether the last placement put this volume in the world — see the class note on unposed
     * joints.
     *
     * <p>⚠️ <b>A cached flag, not a question for the backend</b>, and that is not an optimisation.
     * Asking the volume means a native read, and this is read from the <b>render thread</b> by the
     * in-world outlines while the server thread is creating and destroying bodies in the same
     * world — which is a use-after-free, and it took the JVM down with an access violation the
     * first time anything drew them. A boolean written on the tick is the same answer and cannot
     * do that.
     *
     * <p>False also means {@link #worldPosition()} is stale, which is why a query built on this
     * volume calls {@link #syncNow()} first rather than trusting wherever it last was.
     */
    public boolean isInWorld() {
        return inWorld;
    }

    /** What the last {@link #writeTransform} decided. See {@link #isInWorld()} for why it is cached. */
    private transient boolean inWorld;

    /**
     * Where this volume was last put, <b>measured from its collision world's origin</b> — the same
     * value the backend has.
     *
     * <p>⚠️ Not a level position. A float cannot hold one of those far from spawn, which is the
     * whole reason the world has an origin ({@code CollisionWorld.originX}). Use
     * {@link #worldPositionAbsolute()} for anything compared against a level coordinate.
     *
     * <p>Live and reused, not a copy: read once per query, on the tick thread, immediately after
     * the write. Anything keeping it must copy.
     */
    public Vector3f worldPosition() {
        return position;
    }

    /** Where this volume is <b>in the level</b>, in full precision. */
    public net.minecraft.world.phys.Vec3 worldPositionAbsolute() {
        CollisionWorld world = registeredIn == null ? null : CollisionWorld.existing(registeredIn);
        return world == null
                ? new net.minecraft.world.phys.Vec3(position.x, position.y, position.z)
                : world.absolute(position);
    }

    /** The same, into a caller's vector — for the caller that asks every tick. */
    public org.joml.Vector3d worldPositionAbsolute(org.joml.Vector3d dest) {
        CollisionWorld world = registeredIn == null ? null : CollisionWorld.existing(registeredIn);
        if (world == null) {
            return dest.set(position.x, position.y, position.z);
        }
        return dest.set(position.x + world.originX(), position.y + world.originY(),
                position.z + world.originZ());
    }

    /** How it is turned, in level space. Live and reused — see {@link #worldPosition()}. */
    public Quaternionf worldRotation() {
        return orientation;
    }

    /**
     * The entity this volume belongs to, or null for a tree riding nothing — an editor preview.
     *
     * <p>What a query hands back instead of a native handle: "who did I hit" is an entity question,
     * and this is the only step between the two.
     */
    @Nullable
    public Entity host() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.host();
    }

    /** The level this collider's body rides in, or null when it is not on one — an editor preview. */
    @Nullable
    private Level level() {
        Entity host = host();
        return host == null ? null : host.level();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        release();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        release();
    }

    private void release() {
        // ⚠️ Before anything is torn down, and it is the whole of Unreal's rule about a component
        // that goes away: whoever was inside has to be told they no longer are. A volume released
        // while something stood in it would otherwise leave that graph counting it for ever.
        endAllOverlaps();
        dropPart();
        if (volume != null) {
            volume.close();
            volume = null;
        }
        registeredIn = null;
        registeredChannel = 0L;
        registeredMask = 0L;
        registeredGeneration = -1;
        registeredScale = 0f;
        inWorld = false;
    }
}
