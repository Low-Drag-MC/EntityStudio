package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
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

    @Configurable(name = "es.collider.shape", subConfigurable = true)
    protected final EsShape shape = new EsShape();

    /**
     * What this volume <b>is</b> — one channel, the way an Unreal object has one {@code ObjectType}.
     *
     * <p>Not a set. "This is a hurt volume" is a statement about the volume; "what may find it" is
     * the response table below, and keeping them apart is what lets one side of a pair block while
     * the other only wants telling.
     */
    @Configurable(name = "es.collider.channel", tips = "es.collider.channel.tips")
    protected String channel = CollisionChannels.HURT_ID;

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

    @Override
    public String type() {
        return TYPE;
    }

    // ---- the masks, derived from the table ----

    /** The bit this volume occupies — what a query is looking for when it wants this kind of thing. */
    public long channelBit() {
        return CollisionChannels.bit(channel);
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

    /** The shape itself, to be edited in place — the component owns it and never swaps it. */
    public EsShape shape() {
        return shape;
    }

    /** Where the shape sits relative to its object, to be edited in place. */
    public Vector3f offset() {
        return offset;
    }

    /** The shape's turn relative to its object in degrees, to be edited in place. */
    public Vector3f rotationDegrees() {
        return rotation;
    }

    public String channel() {
        return channel;
    }

    public void setChannel(String channel) {
        this.channel = channel;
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
    /** What was last written to the backend, so a volume that has not moved costs no native call. */
    private final transient Matrix4f world = new Matrix4f();
    private final transient Vector3f position = new Vector3f();
    private final transient Quaternionf orientation = new Quaternionf();
    private final transient Matrix4f local = new Matrix4f();

    /**
     * Follows the object, every tick, on both sides.
     *
     * <p>{@link #updateTick} rather than {@link #updateFrame}: a hit is decided by the server, which
     * has no frames, and a client that placed its volumes on a different clock from the server's
     * would be predicting against a shape the server never had.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        if (level == null) {
            release();
            return;
        }
        // ⚠️ The filter is fixed when the volume is made, so a change to either half of it has to
        // remake the volume. Without this, editing the response table in the Inspector — or a
        // script switching a hurt box off a channel — changes the numbers this component reports
        // and nothing about what the world actually finds. Recreation only happens on a change, so
        // a collider nobody is editing costs the two comparisons below.
        long wantChannel = channelBit();
        long wantMask = queryMask();
        if (volume == null || registeredIn != level
                || registeredChannel != wantChannel || registeredMask != wantMask) {
            release();
            long bit = wantChannel;
            if (bit == 0L) {
                // an asset naming a channel nothing registered: inert, and said once rather than
                // every tick. Zero would match nothing anyway; this is so somebody can find out why
                WarnOnce.warn("collider-channel-" + channel,
                        "[es] collider names channel '{}', which nothing registered — it will never "
                                + "be found. Registered: {}", channel, CollisionChannels.ids());
                return;
            }
            volume = CollisionWorld.of(level).add(shape, bit, wantMask, this);
            registeredIn = level;
            registeredChannel = wantChannel;
            registeredMask = wantMask;
        }
        if (!placeInWorld(world)) {
            volume.setEnabled(false);
            return;
        }
        world.getTranslation(position);
        world.getNormalizedRotation(orientation);
        volume.setTransform(position, orientation);
        volume.setEnabled(true);
    }

    /**
     * This collider's matrix in level space, or false when it has nowhere honest to be.
     *
     * <p>False is the joint-with-no-pose case and nothing else — see the class note. It is asked
     * before every write rather than cached, because "is this bone being posed" changes on the tick
     * a montage starts and ends, which is precisely when a hit matters.
     */
    private boolean placeInWorld(Matrix4f dest) {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (owner == null || tree == null || tree.host() == null) {
            return false;
        }
        if (owner.transform().isBoundToJoint() && !owner.transform().isDrivenByPose()) {
            return false;   // a reference pose is a matrix, not a place
        }
        // ⚠️ At the tick, not at a partial tick. Both sides have to agree on where this volume was,
        // and a server has no partial ticks to agree about.
        tree.hostToWorld(dest, 1f).mul(owner.transform().localToWorld());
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
     * Whether this volume is in the world right now — see the class note on unposed joints.
     *
     * <p>False also means {@link #worldPosition()} is stale, which is why a query built on this
     * volume asks here first rather than sweeping from wherever it last was.
     */
    public boolean isInWorld() {
        return volume != null && volume.isEnabled();
    }

    /**
     * Where this volume was last put, in level space — the same value the backend has.
     *
     * <p>Live and reused, not a copy: this is read once per query by a script node, on the tick
     * thread, immediately after {@link #updateTick} wrote it. Anything keeping it must copy.
     */
    public Vector3f worldPosition() {
        return position;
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
        if (volume != null) {
            volume.close();
            volume = null;
        }
        registeredIn = null;
        registeredChannel = 0L;
        registeredMask = 0L;
    }
}
