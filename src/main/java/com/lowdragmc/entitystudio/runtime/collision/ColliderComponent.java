package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.ChannelRule;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.CollisionProfile;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.collision.ResponseTable;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.debug.DebugDraw;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRetry;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ToggleSelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * One query volume on a body — a hurt box, a shield, a blade, a trigger (doc 41 §4): what an attack finds, a trigger
 * notices and a trace stops at, Unreal's query-only shape components. Nothing to do with walking: the body's one
 * Minecraft box moves it and stops it at terrain ({@code BodyShapeComponent}), and a volume is never consulted for
 * that.
 *
 * <p>Three values decide what it does, as on an Unreal primitive: whether it takes part
 * ({@link #isCollisionEnabled()}), what it is ({@link #objectType()}), and what it does about every channel
 * ({@link #responses()}). A profile ({@link CollisionProfile}; the editor calls it a preset, as Unreal's Details panel
 * does) fills all three. Editing any of them makes the volume {@link CollisionProfiles#CUSTOM Custom}, and a volume on
 * a profile re-reads it every time it is loaded, so changing a profile changes every volume on it — Unreal's rule
 * ({@code InvalidateCollisionProfileName}, {@code FixupData}).
 *
 * <p>It is wherever its object is: the object's world matrix plus this volume's offset and turn. A volume on a joint
 * object follows the animation; one on a plain object follows the body.
 *
 * <p>A bone with no pose has no place to be. A joint nothing poses falls back to its reference pose, a real matrix in
 * the wrong place, and on a dedicated server that is the normal state ({@code ServerPoseEvaluation}, default
 * {@code NEVER}); so a joint-mounted volume is in the world only while its joint is posed. The entity is then met as
 * its own box instead ({@link Body}, "precise first") rather than not at all.
 *
 * <p>Nothing here is replicated, and Unreal's is not either: {@code UPrimitiveComponent} has no replicated collision
 * state, and what flips it is a notify, an ability or a blueprint, all of which run on every machine. Putting a switch
 * behind {@code Switch Has Authority} is the one way to make the two sides disagree (doc 41 §12).
 *
 * <p>Every {@code @ScriptCallable} below is a node (doc 47), named as the Unreal primitive-component function it is. A
 * saved graph stores the script name: where it is pinned with {@code name}, a Java rename leaves the node alone; where
 * it is the Java name, a rename renames the node, so keep the old one in {@code formerNames}. A member's javadoc is
 * what a script author reads: it names other members by their node titles and keeps what only a Java reader needs
 * (sources, design-doc sections) under {@code @implNote}, which the build leaves out.
 */
@ScriptClass(category = "es_collision")
public class ColliderComponent extends ESComponent {

    public static final String TYPE = "collider";

    @Configurable(name = "es.collider.shape", tips = "es.collider.shape.tips", subConfigurable = true)
    protected final EsShape shape = EsShape.forColliders();

    /**
     * Where the shape sits relative to its object, in blocks — a joint's origin is at the joint, so a
     * capsule down a forearm is centred half its length away from its bone.
     */
    @Configurable(name = "es.collider.offset", tips = "es.collider.offset.tips")
    protected Vector3f offset = new Vector3f();

    /** The shape's own turn relative to its object, in degrees, YXZ. Stored as Euler so typed values round-trip. */
    @Configurable(name = "es.collider.rotation", tips = "es.collider.rotation.tips")
    protected Vector3f rotation = new Vector3f();

    // ---- collision: drawn by buildConfigurator, persisted here ----

    /** The profile the three values below follow, or {@link CollisionProfiles#CUSTOM}. */
    @Persisted
    protected ProfileName profile = ProfileName.of(CollisionProfiles.HURT_BOX);

    /** Unreal's {@code CollisionEnabled}: queries, the physics, both, or neither. */
    @Persisted
    protected CollisionEnabled collisionEnabled = CollisionEnabled.QUERY_ONLY;

    /** What this volume is — its object type. One, as an Unreal body has one {@code ObjectType}. */
    @Persisted
    protected ChannelName channel = ChannelName.of(CollisionChannels.HURT_ID);

    /** The response table's stated rows, fallback included ({@link ResponseTable#rules()}). */
    @Persisted
    protected final List<ChannelRule> responses = new ArrayList<>(
            requireProfile(CollisionProfiles.HURT_BOX).responses().rules());

    /**
     * Whether this volume reports what walks into and out of it — Unreal's {@code bGenerateOverlapEvents}. Both sides
     * of a pair must have it on, as in Unreal's {@code CanComponentsGenerateOverlap}. Its starting value comes from how
     * the volume was added: a hurt box off (as Unreal's skeletal mesh component's constructor sets it), a trigger on.
     */
    @Persisted
    protected boolean generateOverlapEvents = false;

    /** What this volume is made of, for a hit's sparks and sounds — Unreal's physical surface. */
    @Configurable(name = "es.collider.surface", tips = "es.collider.surface.tips")
    protected GameplayTag surface = GameplayTag.NONE;

    /**
     * Whether this volume also gets a {@link ColliderPartEntity}, so somebody else's area code — an explosion, another
     * mod's AoE, which only ever calls {@code level.getEntities(box)} — can find it (doc 41 §9.3). Off by default:
     * every {@code getEntities} in the level scans the parts linearly.
     */
    @Configurable(name = "es.collider.expose_part", tips = "es.collider.expose_part.tips")
    protected boolean exposePartEntity = false;

    /**
     * Whether it weighs in the rigid body it is part of — Unreal's shape element's {@code bContributeToMass}. Only with
     * physics on and a rigid body over it.
     */
    @Configurable(name = "es.collider.contribute_to_mass", tips = "es.collider.contribute_to_mass.tips")
    protected boolean contributeToMass = true;

    /**
     * Whether an entity walking into it may step up onto it — yes by default; and then the entity it is part of has its
     * say too (a character's body shape says no for all of it). Its physics shapes only: a solid one, or a rigid
     * body's.
     *
     * @implNote Unreal's {@code CanCharacterStepUpOn}, yes as on Unreal's primitive components; the entity is asked as
     * Unreal asks the actor.
     */
    @Configurable(name = "es.collider.can_character_step_up_on", tips = "es.collider.can_character_step_up_on.tips")
    @ScriptProperty(getter = "canCharacterStepUpOn", setter = "setCanCharacterStepUpOn")
    protected CanBeCharacterBase canCharacterStepUpOn = CanBeCharacterBase.YES;

    /**
     * Whether Minecraft meets it as the faces of blocks: the crosshair stops on it as on a block, blocks go in against
     * it, and torches, ladders, rails, signs and item frames hold on it; what it held drops when it moves or goes. Only
     * where it blocks Vanilla Aim, and only on an entity. Off on a bare collider; the Solid preset and the collider
     * generator put it on. Not sent to the other side, as no collision setting is: a script changing it runs on both.
     *
     * @implNote Ours, doc 83. Unreal has no blocks to meet.
     */
    @Configurable(name = "es.collider.buildable", tips = "es.collider.buildable.tips")
    @ScriptProperty(getter = "isBuildable", setter = "setBuildable")
    protected boolean buildable = false;

    /** The table the rules make, rebuilt when they change. */
    @Nullable
    private transient ResponseTable table;
    /** Open leases — see {@link #lease()}. */
    private transient int leases;
    /** Whether the switch was written while leased — see {@link #lease()}. */
    private transient boolean overridden;

    /**
     * One thing this volume overlaps: another entity's body ({@code otherVolume} null), or a volume —
     * possibly one its own entity carries. Unreal's {@code FOverlapInfo}.
     *
     * <p>Equal by what was met; {@code self} is who this volume rode when the pair opened, kept so the
     * end still reaches that entity when the volume has been taken off it by then.
     */
    static final class Contact {
        @Nullable
        final Entity self;

        final Entity other;

        @Nullable
        final ColliderComponent otherVolume;

        Contact(@Nullable Entity self, Entity other, @Nullable ColliderComponent otherVolume) {
            this.self = self;
            this.other = other;
            this.otherVolume = otherVolume;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Contact that && that.other == other && that.otherVolume == otherVolume;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(other) * 31 + System.identityHashCode(otherVolume);
        }
    }

    /**
     * What this volume is overlapping — Unreal's {@code OverlappingComponents}, and like it kept on both volumes of a
     * pair: whichever of the two noticed first writes it into the other too, so the second one's own update finds the
     * pair already open and says nothing.
     */
    private final transient List<Contact> contacts = new ArrayList<>(0);
    /** The level's ledger the open pairs were counted in — kept, because the end may come after the volume left it. */
    @Nullable
    private transient OverlapLedger ledger;

    private final transient MulticastDelegate<Overlap> beginOverlap = new MulticastDelegate<>();
    private final transient MulticastDelegate<Overlap> endOverlap = new MulticastDelegate<>();
    private final transient MulticastDelegate<Hit> hitDealt = new MulticastDelegate<>();
    private final transient MulticastDelegate<Hit> hitTaken = new MulticastDelegate<>();

    @Override
    public String type() {
        return TYPE;
    }

    // ---- the Java face of the "Add Component ▸ Collider" presets ----

    /** A part that can be hit: {@code HurtBox}, overlap events off. */
    public static ColliderComponent hurtBox(EsShape shape) {
        return withProfile(CollisionProfiles.HURT_BOX, shape, false);
    }

    /** A part that stops blades and arrows: {@code Shield}, overlap events on. */
    public static ColliderComponent shield(EsShape shape) {
        return withProfile(CollisionProfiles.SHIELD, shape, true);
    }

    /** A blade, a claw: {@code AttackVolume} — off until an attack window borrows it — overlap events on. */
    public static ColliderComponent attackVolume(EsShape shape) {
        return withProfile(CollisionProfiles.ATTACK_VOLUME, shape, true);
    }

    /** A region that notices bodies and lit blades: {@code Trigger}, overlap events on. */
    public static ColliderComponent trigger(EsShape shape) {
        return withProfile(CollisionProfiles.TRIGGER, shape, true);
    }

    /**
     * A wall, a floor, a rock: {@code BlockAll}, overlap events off. With no rigid body above it this is a solid that
     * stays where its object is (moved with it when the object moves), which is what scenery needs; under one, a part
     * of that body's shape.
     */
    public static ColliderComponent solid(EsShape shape) {
        return withProfile(CollisionProfiles.BLOCK_ALL, shape, false);
    }

    /** A volume on any profile. */
    public static ColliderComponent withProfile(String profile, EsShape shape, boolean overlapEvents) {
        ColliderComponent volume = new ColliderComponent();
        volume.setProfile(profile);
        volume.generateOverlapEvents = overlapEvents;
        shape.scaled(1f, volume.shape);
        return volume;
    }

    /**
     * The volumes an author means by a name: every active volume on the object called {@code under} and below it (the
     * whole prefab when empty; none when no object is called that), of one of {@code objectTypes} (any when empty).
     * What an Attack Window swings and a Collision Window lights.
     *
     * <p>A name and not a reference because both windows live on montages, which are played on whatever prefab has the
     * animation: the only portable way to point at an object is what it is called, the same reason a bone is a name.
     */
    public static List<ColliderComponent> find(
            PrefabInstance tree, @Nullable String under, Collection<String> objectTypes) {
        List<ColliderComponent> found = new ArrayList<>(2);
        ESObject from =
                under == null || under.isEmpty() ? tree.root() : tree.root().findByName(under);
        if (from != null) {
            collect(from, canonical(objectTypes), found);
        }
        return found;
    }

    /**
     * {@link #find}, and the same in every other prefab worn on {@code tree}'s entity — a weapon mounted beside the body
     * that a montage on the body swings, a shield it raises. In each of them {@code under} is looked for by name too (a
     * rig that follows the body has the body's bone names), and whatever of theirs hangs on {@code under} or below it
     * here counts as below it: a dagger attached to the left hand is under {@code hand_l}, the one in the right is not.
     * This prefab's own first, then the others in the entity's mount order; off an entity, this prefab's alone.
     */
    public static List<ColliderComponent> findWorn(
            PrefabInstance tree, @Nullable String under, Collection<String> objectTypes) {
        List<ColliderComponent> found = find(tree, under, objectTypes);
        ESEntityRuntime entity = tree.entity();
        if (entity == null) {
            return found;
        }
        boolean named = under != null && !under.isEmpty();
        ESObject here = named ? tree.root().findByName(under) : tree.root();
        List<String> types = canonical(objectTypes);
        for (PrefabInstance other : entity.all()) {
            if (other == tree) {
                continue;
            }
            ESObject from = named ? other.root().findByName(under) : other.root();
            if (from != null) {
                collect(from, types, found);
            }
            if (!named || here == null) {
                continue; // unnamed, the whole of every prefab is in already
            }
            other.root().forEachInSubtree(object -> {
                ESObject on = object.attachTarget();
                if (on != null && on.isDescendantOf(here) && (from == null || !object.isDescendantOf(from))) {
                    collect(object, types, found);
                }
            });
        }
        return found;
    }

    private static List<String> canonical(Collection<String> objectTypes) {
        List<String> types = new ArrayList<>(objectTypes.size());
        for (String type : objectTypes) {
            if (type != null && !type.isEmpty()) {
                types.add(CollisionChannels.canonical(type));
            }
        }
        return types;
    }

    /** The active volumes at and below {@code from} of one of {@code types} (any when empty), each once. */
    private static void collect(ESObject from, List<String> types, List<ColliderComponent> into) {
        for (ColliderComponent volume : from.getComponentsInChildren(ColliderComponent.class, new ArrayList<>(4))) {
            if (volume.isActive()
                    && (types.isEmpty() || types.contains(volume.objectType()))
                    && !into.contains(volume)) {
                into.add(volume);
            }
        }
    }

    // ---- a volume no object carries: an attack window's own Shape (doc 41 §7.2) ----

    /**
     * Where a volume that no object carries is put: its parent's matrix, measured from the origin it is
     * given — a bone's, for a window's Shape.
     */
    @FunctionalInterface
    public interface Placement {
        /** @return false when it has nowhere honest to be this tick */
        boolean place(Matrix4f dest, float partialTicks, double originX, double originY, double originZ);

        /** The bone it puts the volume on; empty for none. */
        default String bone() {
            return "";
        }
    }

    /**
     * The bone this volume rides — Unreal's {@code FHitResult.BoneName}: a carried shape's bone, else the nearest
     * object at or above this one that is a joint of the rig; empty for none.
     */
    public String bone() {
        if (placement != null) {
            return placement.bone();
        }
        ESObject joint = jointObject();
        return joint == null ? "" : joint.name();
    }

    /**
     * The nearest object at or above this volume's that is a joint of the rig — what carries it when a pose moves it;
     * null for a carried shape (its {@link Placement} says where it hangs) or a volume no joint carries.
     */
    @Nullable
    public ESObject jointObject() {
        if (placement != null) {
            return null;
        }
        for (ESObject object = owner(); object != null; object = object.parent()) {
            if (object.transform().isBoundToJoint()) {
                return object;
            }
        }
        return null;
    }

    /** The tree a carried volume is on; null for every volume an object carries. */
    @Nullable
    private transient PrefabInstance carriedOn;

    @Nullable
    private transient Placement placement;

    /**
     * A volume no object carries — what an attack window makes for its own Shape (doc 41 §7.2): on {@code tree}'s
     * entity, put where {@code placement} says every time it is ticked, with {@code profile}'s collision and its
     * overlap events on. In the world exactly as a volume of the prefab would be, so a shield's overlaps see it and
     * every query meets it; its owner ticks it ({@link #updateTick}) and ends it ({@link #discard()}), because no
     * object does.
     */
    public static ColliderComponent carried(
            PrefabInstance tree,
            String profile,
            EsShape shape,
            Vector3f offset,
            Vector3f rotation,
            Placement placement) {
        ColliderComponent volume = withProfile(profile, shape, true);
        volume.carriedOn = tree;
        volume.placement = placement;
        volume.offset.set(offset);
        volume.rotation.set(rotation);
        return volume;
    }

    /** Out of the world for good — a carried volume's end: whatever it was overlapping is told so. */
    public void discard() {
        discarded = true;
        release();
    }

    /** Set by {@link #discard()}: a carried volume never comes back, whoever asks where it is. */
    private transient boolean discarded;

    /**
     * Whether this volume may be in the world at all: a component running on its tree, or a carried volume not yet
     * discarded. Asked by everything that places it, not only by the tick: a query aimed at a volume places it first
     * ({@link #syncNow()}), and a disabled component, or a Shape whose window closed from inside its own tick, used to
     * come back into the world that way, never to be taken out again.
     */
    private boolean live() {
        return carriedOn != null ? !discarded : isActive();
    }

    /**
     * The tree this volume is part of — its object's, or for a carried volume the one it rides. Public
     * because a carried volume has no object to ask: a script hearing its tree's overlaps needs it.
     */
    @Override
    @Nullable
    public PrefabInstance tree() {
        return carriedOn != null ? carriedOn : super.tree();
    }

    // ---- the three values ----

    /**
     * The profile this volume follows, or {@code custom} once anything on it was edited, by hand or by a script.
     *
     * @implNote Unreal's {@code GetCollisionProfileName}.
     */
    @ScriptCallable(name = "getCollisionProfileName", pure = true)
    public String profile() {
        return profile.id();
    }

    /**
     * Puts this volume on a profile: its switch, type and table become the profile's, and the switch is written like
     * Set Collision Enabled's, so it wins over an open lease. A profile nothing registered changes no value and makes
     * the volume Custom. A blank name is no profile at all, and changes nothing.
     *
     * @param profile the profile's id — {@code es:hurt_box}, say
     * @implNote Unreal's {@code SetCollisionProfileName}, an unregistered profile as there: {@code LoadProfileData} →
     * {@code InvalidateCollisionProfileName}.
     * Custom rather than keeping the unknown name: kept, it would read back as a preset that applied nothing.
     */
    @ScriptCallable(name = "setCollisionProfileName")
    public void setProfile(@ScriptPin(kind = "collision_profile") String profile) {
        if (profile == null || profile.isBlank()) {
            return;
        }
        String id = profile.strip();
        CollisionProfile values = CollisionProfiles.get(id);
        if (values == null) {
            WarnOnce.warn(
                    "collider-profile-" + id,
                    "collision profile '{}' is not found — the volume "
                            + "keeps its values and is Custom. Registered: {}",
                    id,
                    CollisionProfiles.ids());
            becomeCustom();
            return;
        }
        this.profile = ProfileName.of(id);
        applyValues(values.enabled(), values.objectType(), values.responses(), true);
    }

    /**
     * What this volume is — its object type.
     *
     * @implNote Unreal's {@code GetCollisionObjectType}.
     */
    @ScriptCallable(name = "getCollisionObjectType", pure = true)
    public String objectType() {
        return CollisionChannels.canonical(channel.id());
    }

    /**
     * Makes this volume a different kind of thing — another object type. It makes the volume Custom, even when it
     * names the same type. A blank type changes nothing.
     *
     * @param objectType the channel it is from now on
     * @implNote Unreal's {@code SetCollisionObjectType}, which makes the component Custom even for the same type too.
     */
    @ScriptCallable(name = "setCollisionObjectType")
    public void setObjectType(@ScriptPin(kind = "collision_object_type") String objectType) {
        if (objectType == null || objectType.isBlank()) {
            return;
        }
        applyValues(collisionEnabled, objectType.strip(), responses(), false);
        becomeCustom();
    }

    /** The bit of {@link #objectType()} — what a query looking for this kind of thing filters on. */
    public long objectTypeBit() {
        return CollisionChannels.bit(objectType());
    }

    /** What this volume does about every channel. */
    public ResponseTable responses() {
        ResponseTable current = table;
        if (current == null) {
            current = ResponseTable.fromRules(responses);
            table = current;
        }
        return current;
    }

    /**
     * What this volume does about one channel. A blank channel is nothing, and nothing is ignored.
     *
     * @param channel the other side's channel
     * @implNote Unreal's {@code GetCollisionResponseToChannel}.
     */
    @ScriptCallable(name = "getCollisionResponseToChannel", pure = true)
    public ChannelResponse responseTo(@ScriptPin(kind = "collision_channel") String channel) {
        if (channel == null || channel.isBlank()) {
            return ChannelResponse.IGNORE;
        }
        return responses().get(channel.strip());
    }

    /**
     * Changes what this volume does about one channel. A change makes the volume Custom; the same answer, or a blank
     * channel, changes nothing.
     *
     * @param channel  the other side's channel
     * @param response Ignore: not seen at all; Overlap: seen, and a query carries on past it; Block: seen, and a
     *                 query stops at it
     * @implNote Unreal's {@code SetCollisionResponseToChannel}.
     */
    @ScriptCallable(name = "setCollisionResponseToChannel")
    public void setResponse(@ScriptPin(kind = "collision_channel") String channel, ChannelResponse response) {
        if (channel == null || channel.isBlank() || response == null) {
            return;
        }
        String id = channel.strip();
        if (responseTo(id) != response) {
            setResponses(responses().with(id, response));
        }
    }

    /**
     * Sets what this volume does about every channel, including channels registered later.
     *
     * @param response block, overlap, or ignore
     * @implNote Unreal's {@code SetCollisionResponseToAllChannels}.
     */
    @ScriptCallable(name = "setCollisionResponseToAllChannels")
    public void setResponseToAll(ChannelResponse response) {
        if (response != null) {
            setResponses(ResponseTable.all(response));
        }
    }

    /** Unreal's {@code SetCollisionResponseToChannels}: a different table makes the volume Custom. */
    public void setResponses(ResponseTable responses) {
        if (responses.equals(responses())) {
            return;
        }
        applyValues(collisionEnabled, objectType(), responses, false);
        becomeCustom();
    }

    /**
     * Unreal's {@code InvalidateCollisionProfileName}: a volume whose values were edited no longer follows a profile,
     * even if the edit happens to land on another profile's values; it is Custom until somebody picks one.
     */
    private void becomeCustom() {
        profile = ProfileName.of(CollisionProfiles.CUSTOM);
    }

    /** @param writesSwitch whether {@code enabled} is written rather than carried over — see {@link #setProfile} */
    private void applyValues(
            CollisionEnabled enabled, String objectType, ResponseTable responses, boolean writesSwitch) {
        CollisionEnabled was = collisionMode();
        this.collisionEnabled = enabled;
        if (writesSwitch && leases > 0) {
            overridden = true;
        }
        this.channel = ChannelName.of(objectType);
        this.responses.clear();
        this.responses.addAll(responses.rules());
        this.table = responses;
        // what this volume answers is what "precise first" asks its entity about
        Body.volumesChanged(host());
        switchChanged(was);
    }

    private static CollisionProfile requireProfile(String id) {
        CollisionProfile found = CollisionProfiles.get(id);
        if (found == null) {
            // the registry is bootstrapped before any component class loads in the game; a bare unit
            // test may reach here first
            CollisionProfiles.bootstrap();
            found = CollisionProfiles.get(id);
        }
        return found;
    }

    // ---- the switch, and borrowing it ----

    /**
     * What this volume takes part in right now: the switch, found by queries too while leases are open, unless
     * somebody wrote the switch while they were. See Borrow Collision.
     *
     * @implNote Unreal's {@code GetCollisionEnabled}.
     */
    @ScriptCallable(name = "getCollisionEnabled", pure = true)
    public CollisionEnabled collisionMode() {
        return leases > 0 && !overridden ? collisionEnabled.withQuery() : collisionEnabled;
    }

    /**
     * Whether this volume takes part in anything right now.
     *
     * @implNote Unreal's {@code IsCollisionEnabled}.
     */
    @ScriptCallable(pure = true)
    public boolean isCollisionEnabled() {
        return collisionMode() != CollisionEnabled.NO_COLLISION;
    }

    /**
     * Whether queries find it right now.
     *
     * @implNote Unreal's {@code IsQueryCollisionEnabled}.
     */
    @ScriptCallable(pure = true)
    public boolean isQueryCollisionEnabled() {
        return collisionMode().hasQuery();
    }

    /**
     * Whether it is solid right now.
     *
     * @implNote Unreal's {@code IsPhysicsCollisionEnabled}.
     */
    @ScriptCallable(pure = true)
    public boolean isPhysicsCollisionEnabled() {
        return collisionMode().hasPhysics();
    }

    /**
     * Sets what this volume takes part in. At runtime this is the switch, and it wins over any open lease from now on.
     * A change makes the volume Custom; borrowing (Borrow Collision) does not, because it writes nothing.
     *
     * <p>Off is immediate: the volume leaves the world and every overlap it is in ends, so an attack already sweeping
     * this tick no longer finds it. On waits for the volume's next placement.
     *
     * <p>Physics on and no rigid body over it, it is a solid that follows its object: what it blocks bumps into it and
     * is pushed, and an entity it blocks walks into it as a wall — never its own.
     *
     * <p>Do not put it behind Switch Has Authority: the switch is not replicated, because what flips it (a notify, an
     * ability, a script) already runs on every copy of the entity. Set on one side only, the two sides disagree, which
     * shows as a client drawing hits the server refuses and reads as lag rather than as a bug.
     *
     * @param enabled queries, the physics, both, or neither
     * @implNote Unreal's {@code SetCollisionEnabled}, which also makes the component Custom and is not replicated
     * either. On waits for the next placement because the placement is the only thing that knows where the volume is.
     */
    @ScriptCallable
    public void setCollisionEnabled(CollisionEnabled enabled) {
        if (enabled == null) {
            return;
        }
        CollisionEnabled was = collisionMode();
        if (collisionEnabled != enabled) {
            collisionEnabled = enabled;
            becomeCustom();
        }
        if (leases > 0) {
            overridden = true;
        }
        switchChanged(was);
    }

    /** A query volume on or off: Query Only, or No Collision. */
    public void setCollisionEnabled(boolean enabled) {
        setCollisionEnabled(enabled ? CollisionEnabled.QUERY_ONLY : CollisionEnabled.NO_COLLISION);
    }

    /**
     * Borrows the switch: while any lease is open the volume is on; the last one
     * closed leaves the switch as it was — or as somebody wrote it meanwhile. What an attack window
     * does to the blades it swings, so two windows swinging one blade cannot switch each other off.
     * Keep the lease and return it: a lease never returned is a volume left on.
     *
     * @return what {@code Return Collision} takes
     * @implNote doc 41 §4.3.
     */
    @ScriptCallable(name = "borrowCollision")
    public CollisionLease lease() {
        CollisionEnabled was = collisionMode();
        if (leases == 0) {
            overridden = false;
        }
        leases++;
        switchChanged(was);
        return new CollisionLease(this);
    }

    /** How many leases are open. */
    public int leaseCount() {
        return leases;
    }

    /**
     * The switch as it was last written — by a profile, Set Collision Enabled or the editor — without the leases
     * {@link #collisionMode()} adds on top. For the debugger ({@link ColliderReading}): "on, because an attack window
     * borrows it" and "on" are the two answers to "why is this blade hitting", and the effective mode alone cannot tell
     * them apart.
     */
    public CollisionEnabled switchMode() {
        return collisionEnabled;
    }

    /**
     * Whether the switch was written while leases were open, which overrules them until the last is returned
     * (see Borrow Collision) — the one reason an open lease leaves a volume off, which nothing else here says.
     */
    public boolean isLeaseOverridden() {
        return overridden;
    }

    /**
     * Gives one lease back. The last one leaves the volume off at its next placement, not now, unlike a write of the
     * switch ({@link #setCollisionEnabled}), which is immediate. Deferred because a combo's windows hand the blade from
     * one to the next inside one dispatch, the old one's END delivered before the new one's BEGIN. Switched off on the spot, the blade
     * left the world and came back, and a shield it was in heard an end and a fresh begin: its parry twice
     * (doc 41 §7.1).
     */
    void returnLease() {
        if (leases == 0) {
            return;
        }
        leases--;
        Body.volumesChanged(host());
    }

    private void switchChanged(CollisionEnabled was) {
        CollisionEnabled now = collisionMode();
        if (now == was) {
            return;
        }
        if (was.hasQuery() && !now.hasQuery()) {
            if (volume != null) {
                volume.setEnabled(false);
            }
            inWorld = false;
            outOfWorld = OutOfWorld.SWITCHED_OFF;
            leaveRoofs();
            endAllOverlaps();
        }
        if (was.hasPhysics() && !now.hasPhysics()) {
            dropSolid();
        }
        Body.volumesChanged(host());
    }

    // ---- overlap events ----

    /**
     * Whether this volume reports what walks in and out. A mesh never does, whatever it is set to: it is met, and
     * looks for nothing.
     *
     * @implNote Unreal's {@code GetGenerateOverlapEvents}. A mesh as Unity's concave MeshCollider, which cannot be a
     * trigger.
     */
    @ScriptCallable(name = "getGenerateOverlapEvents", pure = true)
    public boolean isGeneratingOverlapEvents() {
        return generateOverlapEvents && shape.canQuery();
    }

    /**
     * Whether this volume reports what walks in and out. Off ends every overlap this volume was holding.
     *
     * @param generate on or off
     * @implNote Unreal's {@code SetGenerateOverlapEvents}.
     */
    @ScriptCallable
    public void setGenerateOverlapEvents(boolean generate) {
        if (generateOverlapEvents == generate) {
            return;
        }
        generateOverlapEvents = generate;
        if (!generate) {
            endAllOverlaps();
        }
    }

    /**
     * The entities this volume is overlapping, once each — this volume's own entity included, when it is overlapping
     * one of that entity's other volumes. Read off the set the volume keeps, so it agrees with its overlap events;
     * empty unless the volume reports overlaps.
     *
     * <p>Not a query: Component Overlap Actors is the one that asks the world.
     *
     * @implNote Unreal's {@code GetOverlappingActors}, which includes the component's own actor the same way. A volume
     * that reports nothing is not answered with a fresh sweep: that would make this mean two things.
     */
    @ScriptCallable(name = "getOverlappingActors", pure = true)
    public List<Entity> overlapping() {
        List<Entity> out = new ArrayList<>(contacts.size());
        for (Contact contact : contacts) {
            if (!out.contains(contact.other)) {
                out.add(contact.other);
            }
        }
        return out;
    }

    /**
     * The volumes this volume is overlapping. Bodies are not volumes, so a body inside is in
     * {@code Get Overlapping Actors} and not here.
     *
     * @implNote Unreal's {@code GetOverlappingComponents}.
     */
    @ScriptCallable(name = "getOverlappingComponents", pure = true)
    public List<ColliderComponent> overlappingVolumes() {
        List<ColliderComponent> out = new ArrayList<>(contacts.size());
        for (Contact contact : contacts) {
            if (contact.otherVolume != null) {
                out.add(contact.otherVolume);
            }
        }
        return out;
    }

    /**
     * Every entity this volume's own shape touches where it stands, asking the world now. The shape is authored once,
     * as a collider following its bone, and never typed in again here.
     *
     * <p>Object Types empty asks as this volume — its own type and its own table. Listed, it finds whoever is one of
     * those types.
     *
     * <p>A volume that is off, or out of the world (on a bone with no pose this tick), finds nothing. A blade is off
     * outside its attack windows: switch it on, or ask with a trigger, to know what is near it. This volume itself is
     * always left out.
     *
     * @param objectTypes    the object types it finds; none to ask as this volume
     * @param actorsToIgnore entities left out entirely
     * @param ignoreSelf     leave the body carrying this volume out
     * @param drawDebugType  draw the query: for a frame, for Draw Time, or for good
     * @param traceColor     the colour the query is drawn in
     * @param traceHitColor  the colour of what it found
     * @param drawTime       how long a Draw Time drawing stays, seconds
     * @implNote Unreal's {@code ComponentOverlapActors}. An empty list in Unreal ({@code ComponentOverlapComponents})
     * hands an invalid object filter to {@code ComponentOverlapMulti}, which then asks as the component, as ours does.
     * Ours: the volume's current place rather than a transform pin, and Ignore Self. A component created with No
     * Collision has no physics state in Unreal ({@code ShouldCreatePhysicsState}), and
     * {@code FBodyInstance::OverlapMulti} then finds nothing.
     */
    @ScriptCallable(keywords = {"area", "overlap"})
    @ScriptPin(split = true)
    public OverlapResults componentOverlapActors(
            @ScriptPin(kind = "collision_object_types") String objectTypes,
            @Nullable List<Entity> actorsToIgnore,
            @ScriptPin(defaultValue = "true") boolean ignoreSelf,
            DrawDebugTrace drawDebugType,
            @ScriptPin(kind = "color", defaultValue = DebugDraw.RED_PIN) int traceColor,
            @ScriptPin(kind = "color", defaultValue = DebugDraw.GREEN_PIN) int traceHitColor,
            @ScriptPin(defaultValue = "5") float drawTime) {
        OverlapQuery query = Collision.overlapVolume(this).world(false);
        if (objectTypes != null && !objectTypes.isBlank()) {
            query.byObjectTypes(CollisionLibrary.types(objectTypes.trim()));
        }
        List<OverlapResult> found = new ArrayList<>(2);
        CollisionLibrary.common(
                        query,
                        "componentOverlapActors",
                        ignoreSelf ? host() : null,
                        actorsToIgnore,
                        drawDebugType,
                        traceColor,
                        traceHitColor,
                        drawTime)
                .multi(found);
        return OverlapResults.of(found);
    }

    /**
     * Whether this volume is overlapping an entity right now, by its body or by any of its volumes. Like Get
     * Overlapping Actors, false unless the volume reports overlaps.
     *
     * @param other who to ask about
     * @implNote Unreal's {@code IsOverlappingActor}.
     */
    @ScriptCallable(name = "isOverlappingActor", pure = true)
    public boolean isOverlapping(Entity other) {
        for (Contact contact : contacts) {
            if (contact.other == other) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether another volume is inside this one right now.
     *
     * @param other the other volume — an overlap's Other Comp, a Get Component
     * @implNote Unreal's {@code IsOverlappingComponent}.
     */
    @ScriptCallable(name = "isOverlappingComponent", pure = true)
    public boolean isOverlapping(ColliderComponent other) {
        // a contact with a body, not a volume, has no other volume, and nothing is not overlapping: every overlap
        // Unreal keeps is with a component (IsOverlappingComponent). End Overlap's Other Comp is nothing when a
        // body left
        if (other == null) {
            return false;
        }
        for (Contact contact : contacts) {
            if (contact.otherVolume == other) {
                return true;
            }
        }
        return false;
    }

    /**
     * Leaves an entity out of this volume's own queries — its overlaps and the sweeps it makes as an attack's source.
     * A pair already open with it ends now, and no pair opens while either side ignores the other. Not saved: who to
     * ignore is a decision of the running game.
     *
     * <p>Should Ignore starts ticked.
     *
     * @param actor        the body to leave out, or see again
     * @param shouldIgnore false takes it back
     * @implNote Unreal's {@code IgnoreActorWhenMoving}, which does the same for the component's overlaps and is not
     * saved either. Two differences from Unreal, both on purpose (doc 41 §16.1): the pair ends now, where Unreal leaves
     * it until this component next updates its overlaps; and a pair is refused when either side ignores the other,
     * where Unreal asks only the side updating ({@code UpdateOverlapsImpl} with this component's
     * {@code InitSweepCollisionParams}) — so there a pair one side ignores ends on that side's update and begins again
     * on the other's. Should Ignore starts ticked, unlike Unreal's node, because a node called Ignore is placed to
     * ignore.
     */
    @ScriptCallable(name = "ignoreActorWhenMoving")
    public void ignoreWhenOverlapping(Entity actor, @ScriptPin(defaultValue = "true") boolean shouldIgnore) {
        pruneIgnored();
        if (actor == null) {
            return;
        }
        if (!shouldIgnore) {
            ignoredEntities.remove(actor);
            return;
        }
        if (!ignoredEntities.contains(actor)) {
            ignoredEntities.add(actor);
        }
        for (Contact contact : List.copyOf(contacts)) {
            if (contact.other == actor && contacts.contains(contact)) {
                endPair(contact);
            }
        }
    }

    /**
     * The entities Ignore Actor When Moving leaves out.
     *
     * @implNote Unreal's {@code GetMoveIgnoreActors}.
     */
    @ScriptCallable(name = "getMoveIgnoreActors", pure = true)
    public List<Entity> ignoredWhenOverlapping() {
        pruneIgnored();
        return List.copyOf(ignoredEntities);
    }

    /**
     * Sees every entity again, from its next overlap update.
     *
     * @implNote Unreal's {@code ClearMoveIgnoreActors}.
     */
    @ScriptCallable(name = "clearMoveIgnoreActors")
    public void clearIgnoredWhenOverlapping() {
        ignoredEntities.clear();
    }

    /**
     * Leaves one other volume out of this volume's own queries: as Ignore Actor When Moving, for one part of a body
     * rather than all of it. A pair already open with it ends. Not saved. Should Ignore starts ticked on a script node,
     * as Ignore Actor When Moving's does.
     *
     * @param component    the volume to leave out, or see again — an overlap's Other Comp, a Get Component
     * @param shouldIgnore false takes it back
     * @implNote Unreal's {@code IgnoreComponentWhenMoving}.
     */
    @ScriptCallable(name = "ignoreComponentWhenMoving")
    public void ignoreVolumeWhenOverlapping(
            ColliderComponent component, @ScriptPin(defaultValue = "true") boolean shouldIgnore) {
        pruneIgnored();
        if (component == null || component == this) {
            return;
        }
        if (!shouldIgnore) {
            ignoredVolumes.remove(component);
            return;
        }
        if (!ignoredVolumes.contains(component)) {
            ignoredVolumes.add(component);
        }
        for (Contact contact : List.copyOf(contacts)) {
            if (contact.otherVolume == component && contacts.contains(contact)) {
                endPair(contact);
            }
        }
    }

    /**
     * The volumes Ignore Component When Moving leaves out.
     *
     * @implNote Unreal's {@code GetMoveIgnoreComponents}.
     */
    @ScriptCallable(name = "getMoveIgnoreComponents", pure = true)
    public List<ColliderComponent> ignoredVolumesWhenOverlapping() {
        pruneIgnored();
        return List.copyOf(ignoredVolumes);
    }

    /**
     * Sees every volume again.
     *
     * @implNote Unreal's {@code ClearMoveIgnoreComponents}.
     */
    @ScriptCallable(name = "clearMoveIgnoreComponents")
    public void clearIgnoredVolumesWhenOverlapping() {
        ignoredVolumes.clear();
    }

    private final transient List<Entity> ignoredEntities = new ArrayList<>(0);
    private final transient List<ColliderComponent> ignoredVolumes = new ArrayList<>(0);

    /**
     * Forgets what has gone for good — Unreal's stale-reference sweep on the same lists ({@code IgnoreActorWhenMoving},
     * {@code CopyArrayOfMoveIgnoreActors}). An arena trigger ignoring each mob after its first entry kept every mob it
     * had ever seen, and scanned them all in every query it asked.
     */
    private void pruneIgnored() {
        ignoredEntities.removeIf(ColliderComponent::goneForGood);
        // a volume whose tree was released is nowhere any more; one on a tree put in the level by itself has no
        // entity to be gone with, and stays until its tree goes
        ignoredVolumes.removeIf(volume ->
                volume.discarded || volume.tree() == null || volume.host() != null && goneForGood(volume.host()));
    }

    /**
     * Whether this entity object will never be in a level again. A player changing dimension is the same
     * object on the other side, so it is not; any other removal is.
     */
    private static boolean goneForGood(@Nullable Entity entity) {
        if (entity == null) {
            return false;
        }
        Entity.RemovalReason reason = entity.getRemovalReason();
        return reason != null && !(reason == Entity.RemovalReason.CHANGED_DIMENSION && entity instanceof Player);
    }

    /** Leaves what this volume ignores out of a query it asks — see {@link #ignoreWhenOverlapping}. */
    public <Q extends CollisionQuery<Q>> Q ignoringWhatItIgnores(Q query) {
        pruneIgnored();
        for (int i = 0; i < ignoredEntities.size(); i++) {
            query.ignore(ignoredEntities.get(i));
        }
        for (int i = 0; i < ignoredVolumes.size(); i++) {
            query.ignoreVolumes(ignoredVolumes.get(i));
        }
        return query;
    }

    private boolean ignores(@Nullable Entity entity) {
        return entity != null && ignoredEntities.contains(entity);
    }

    private boolean ignoresVolume(@Nullable ColliderComponent other) {
        return other != null && ignoredVolumes.contains(other);
    }

    /**
     * Every pair this volume holds, as its {@link #onBeginOverlap} listeners were told them — for a
     * listener that arrives after they opened and has to catch up, as a script starting inside a
     * trigger does.
     */
    public List<Overlap> openOverlaps() {
        List<Overlap> out = new ArrayList<>(contacts.size());
        for (Contact contact : contacts) {
            out.add(new Overlap(this, contact.self, contact.other, contact.otherVolume));
        }
        return out;
    }

    /** How many pairs this volume holds — {@link #openOverlaps}'s size without the copies, for a line drawn every frame. */
    public int openOverlapCount() {
        return contacts.size();
    }

    /** Whether this volume still holds the pair {@code overlap} describes. */
    public boolean holds(Overlap overlap) {
        return overlap.volume() == this
                && contacts.contains(new Contact(overlap.self(), overlap.other(), overlap.otherVolume()));
    }

    // ---- this volume's events (doc 41 §6.1): Unreal's component delegates ----

    /**
     * Something started overlapping this volume — Unreal's {@code OnComponentBeginOverlap}. Both volumes of a pair hear
     * it, each first in its own {@link Overlap}; a body has no volume, so its side is its entity's
     * {@link Body#onBeginOverlap}. The volume needs Overlap Events on, and so does the other when it is a volume.
     */
    public Subscription onBeginOverlap(Consumer<Overlap> listener) {
        return beginOverlap.add(listener);
    }

    /**
     * Something stopped overlapping this volume — including for reasons that are not movement: this volume switched
     * off, its events turned off, out of its pose, released, or the other entity leaving the world.
     */
    public Subscription onEndOverlap(Consumer<Overlap> listener) {
        return endOverlap.add(listener);
    }

    /** An attack swung with this volume found something — the attacker's side, at the volume. */
    public Subscription onHit(Consumer<Hit> listener) {
        return hitDealt.add(listener);
    }

    /** An attack found this volume — the defender's side, at the part that was struck. */
    public Subscription onTakeHit(Consumer<Hit> listener) {
        return hitTaken.add(listener);
    }

    /** Tells this volume's {@link #onHit} listeners — for {@code HitEvents}, which sends hits. */
    public void broadcastHit(Hit hit) {
        hitDealt.broadcast(hit);
    }

    /** Tells this volume's {@link #onTakeHit} listeners — for {@code HitEvents}. */
    public void broadcastTakeHit(Hit hit) {
        hitTaken.broadcast(hit);
    }

    // ---- a prefab's volumes, as a script hears them (ESEvent) ----

    /**
     * Something started overlapping one of this prefab's volumes — Unreal's {@code OnComponentBeginOverlap}, for the
     * volume a script names (its object's Name) or, unnamed, for every volume of the script's prefab: the ones on its
     * objects and an attack window's Shape alike. A script that starts inside something is told once it has begun
     * ({@code UpdateInitialOverlaps}).
     *
     * <p>Heard through the entity's volume-level stream and kept to the script's own tree: a window's Shape is on the
     * tree and on no object, so a per-object subscription would not hear it. Both sides.
     */
    public static final ESEvent<PrefabInstance, Overlap> ON_COMPONENT_BEGIN_OVERLAP = overlapEvent(
                    "es:collider/begin_overlap",
                    "es.event.collider.begin_overlap",
                    "kg.node.es_on_overlap_begin",
                    true,
                    (body, listener) -> body.onComponentBeginOverlap(listener))
            .replay(
                    tree -> {
                        List<Overlap> open = new ArrayList<>(0);
                        for (ColliderComponent volume :
                                tree.root().getComponentsInChildren(ColliderComponent.class, new ArrayList<>(2))) {
                            open.addAll(volume.openOverlaps());
                        }
                        return open;
                    },
                    (tree, overlap) ->
                            overlap.volume() != null && overlap.volume().holds(overlap))
            .build();

    /** Something stopped overlapping one of this prefab's volumes — Unreal's {@code OnComponentEndOverlap}. */
    public static final ESEvent<PrefabInstance, Overlap> ON_COMPONENT_END_OVERLAP = overlapEvent(
                    "es:collider/end_overlap",
                    "es.event.collider.end_overlap",
                    "kg.node.es_on_overlap_end",
                    false,
                    (body, listener) -> body.onComponentEndOverlap(listener))
            .closes(ON_COMPONENT_BEGIN_OVERLAP)
            .build();

    /**
     * A tree with no entity under it has no volume-level stream to hear: its own volumes are asked one by one —
     * each tells its own delegates whatever it rides ({@link #sendComponentEvent}). The volumes it has when the
     * script subscribes; a volume added to it later is not heard.
     */
    private static Subscription ownVolumes(PrefabInstance tree, Consumer<? super Overlap> listener, boolean begin) {
        List<Subscription> each = new ArrayList<>(2);
        for (ColliderComponent volume :
                tree.root().getComponentsInChildren(ColliderComponent.class, new ArrayList<>(2))) {
            Consumer<Overlap> hear = listener::accept;
            each.add(begin ? volume.onBeginOverlap(hear) : volume.onEndOverlap(hear));
        }
        return each.isEmpty() ? Subscription.NONE : () -> each.forEach(Subscription::close);
    }

    private static ESEvent.Builder<PrefabInstance, Overlap> overlapEvent(
            String id,
            String label,
            String docs,
            boolean begin,
            BiFunction<Body, Consumer<Overlap>, Subscription> subscribe) {
        return ESEvent.builder(id, label, PrefabInstance.class, Overlap.class)
                .docs(docs)
                .category("es.event.category.collision")
                .providedBy("es.event.provider.collider")
                .subscriber((tree, listener) -> tree.host() == null
                        ? ownVolumes(tree, listener, begin)
                        : subscribe.apply(Body.of(tree.host()), overlap -> {
                            // the volume's tree, not its object's: a window's Shape is on this tree and on no object
                            if (overlap.volume() != null && overlap.volume().tree() == tree) {
                                listener.accept(overlap);
                            }
                        }))
                .locator(ESEventLocators.single(ESObject::tree, "es.event.locator.own_tree"))
                .filter(
                        "volume",
                        "es.event.filter.volume",
                        TypeHandles.STRING,
                        (name, overlap) -> name.equals(nameOf(overlap.volume())))
                .param("other", Entity.class, "es.event.param.other", Overlap::other)
                .param("name", String.class, "es.event.param.volume_name", overlap -> nameOf(overlap.volume()))
                .param("otherPart", String.class, "es.event.param.other_part", overlap -> nameOf(overlap.otherVolume()))
                .param("overlappedComponent", ESComponent.class, "es.event.param.overlapped_component", Overlap::volume)
                .param("otherComp", ESComponent.class, "es.event.param.other_component", Overlap::otherVolume);
    }

    /** The object a volume sits on, which is what an author named it by; empty for a window's Shape. */
    public static String nameOf(@Nullable ColliderComponent volume) {
        ESObject owner = volume == null ? null : volume.owner();
        return owner == null ? "" : owner.name();
    }

    // ---- the rest of what an author sets ----

    public GameplayTag surface() {
        return surface;
    }

    public void setSurface(GameplayTag surface) {
        this.surface = surface == null ? GameplayTag.NONE : surface;
    }

    /** The shape itself, to be edited in place — the component owns it and never swaps it. */
    public EsShape shape() {
        return shape;
    }

    /** Where the shape sits relative to its object, in blocks — the same units as the shape. */
    public Vector3f offset() {
        return offset;
    }

    /** The shape's turn relative to its object in degrees, to be edited in place. */
    public Vector3f rotationDegrees() {
        return rotation;
    }

    public void setExposePartEntity(boolean expose) {
        this.exposePartEntity = expose;
    }

    // ---- loading ----

    /**
     * Reads the values back, and then a volume on a profile takes the profile's current values: a changed profile
     * changes every volume on it — Unreal's {@code FixupData} → {@code LoadProfileData}.
     */
    @Override
    public void deserialize(CompoundTag tag) {
        super.deserialize(tag);
        table = null;
        // a profile not registered keeps its name here, unlike setProfile and unlike Unreal's load: a file names a
        // profile from a settings table that may simply not be loaded, and Custom would lose the link on save
        CollisionProfile values = CollisionProfiles.get(profile.id());
        if (values != null) {
            applyValues(values.enabled(), values.objectType(), values.responses(), false);
        }
    }

    // ---- the Inspector ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(collisionRows());
    }

    /**
     * The collision fold, in Unreal's order: preset, switch, object type, overlap events, then the
     * response grid — one row per registered channel, three toggles each. Every row polls, so picking a
     * preset redraws the grid and editing a cell turns the preset row to Custom.
     *
     * <p>The choices poll too: a profile or channel a settings table declares while this panel is open
     * (saved in another tab) is offered here on the next tick, not the next time the object is picked.
     */
    private Configurator collisionRows() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.collider.collision", false);
        group.setTips("es.collider.collision.tips");

        SelectorConfigurator<String> profileRow = new SelectorConfigurator<>(
                "es.collider.preset",
                this::profile,
                chosen -> {
                    if (!CollisionProfiles.CUSTOM.equals(chosen)) {
                        setProfile(chosen);
                    } else {
                        becomeCustom();
                    }
                },
                profile.id(),
                true,
                presetChoices(),
                ProfileName::labelKey);
        profileRow.setTips("es.collider.preset.tips");
        profileRow.setId("es_collider_preset");
        group.addConfigurator(liveChoices(profileRow, this::presetChoices));

        SelectorConfigurator<CollisionEnabled> enabledRow = new SelectorConfigurator<>(
                "es.collider.collision_enabled",
                () -> collisionEnabled,
                (CollisionEnabled chosen) -> setCollisionEnabled(chosen),
                CollisionEnabled.QUERY_ONLY,
                true,
                List.of(CollisionEnabled.values()),
                ColliderComponent::collisionEnabledLabel);
        enabledRow.setTips("es.collider.collision_enabled.tips");
        enabledRow.setId("es_collider_enabled");
        group.addConfigurator(enabledRow);

        SelectorConfigurator<String> typeRow = new SelectorConfigurator<>(
                "es.collider.object_type",
                this::objectType,
                this::setObjectType,
                objectType(),
                true,
                objectTypeChoices(),
                ColliderComponent::channelLabel);
        typeRow.setTips("es.collider.object_type.tips");
        group.addConfigurator(liveChoices(typeRow, this::objectTypeChoices));

        BooleanConfigurator eventsRow = new BooleanConfigurator(
                "es.collider.overlap_events", () -> generateOverlapEvents, this::setGenerateOverlapEvents, false, true);
        eventsRow.setTips("es.collider.overlap_events.tips");
        group.addConfigurator(eventsRow);

        group.addConfigurator(responseGrid(
                ColliderComponent::registeredChannels, this::responseTo, this::setResponse, "es_collider_response_"));
        return group;
    }

    /** The lang key of a Collision Enabled value. */
    public static String collisionEnabledLabel(CollisionEnabled value) {
        return "es.collision.enabled." + value.name().toLowerCase(Locale.ROOT);
    }

    /** Every registered profile a volume may be on, then Custom — and the one it is on, registered or not. */
    private List<String> presetChoices() {
        List<String> profiles = new ArrayList<>(CollisionProfiles.ids());
        profiles.remove(CollisionProfiles.WORLD);
        profiles.add(CollisionProfiles.CUSTOM);
        if (!profiles.contains(profile.id())) {
            profiles.add(profile.id());
        }
        return profiles;
    }

    private List<String> objectTypeChoices() {
        List<String> types = new ArrayList<>(CollisionChannels.ids(CollisionChannels.Kind.OBJECT));
        if (!types.contains(objectType())) {
            types.add(objectType());
        }
        return types;
    }

    /** The grid's rows: object channels first, then trace channels, each in id order (the order of the bits). */
    public static List<String> registeredChannels() {
        List<String> channels = new ArrayList<>(CollisionChannels.ids(CollisionChannels.Kind.OBJECT));
        channels.addAll(CollisionChannels.ids(CollisionChannels.Kind.TRACE));
        return channels;
    }

    /**
     * Keeps a dropdown's choices in step with {@code choices}, compared each tick: what a settings table
     * declares while the panel is open is offered without building the panel again.
     */
    public static <T> SelectorConfigurator<T> liveChoices(SelectorConfigurator<T> row, Supplier<List<T>> choices) {
        AtomicReference<List<T>> shown = new AtomicReference<>(List.copyOf(choices.get()));
        row.addEventListener(UIEvents.TICK, event -> {
            List<T> now = choices.get();
            if (!now.equals(shown.get())) {
                shown.set(List.copyOf(now));
                row.selector.setCandidates(now);
            }
        });
        return row;
    }

    /**
     * The response grid: one row per channel, three toggles each, every name at one width so the toggles form columns
     * as Unreal's do. Shared by a collider's fold and a profile's row in the collision settings tab, so a profile is
     * written exactly the way a volume on it is read. The rows follow {@code channels}, compared each tick: a channel
     * declared while the grid is open gets its row then, rather than when the panel is next built.
     *
     * @param idPrefix every row is addressable — {@code es_collider_response_attack}, its toggles
     *                 {@code ..._ignore}, {@code ..._overlap}, {@code ..._block} — so a scenario presses
     *                 the actual toggle rather than calling what it is wired to
     */
    public static ConfiguratorGroup responseGrid(
            Supplier<List<String>> channels,
            Function<String, ChannelResponse> get,
            BiConsumer<String, ChannelResponse> set,
            String idPrefix) {
        return new ResponseGrid(channels, get, set, idPrefix);
    }

    private static final class ResponseGrid extends ConfiguratorGroup {

        private static final List<ChannelResponse> CHOICES = List.of(ChannelResponse.values());

        private final Supplier<List<String>> channels;
        private final Function<String, ChannelResponse> get;
        private final BiConsumer<String, ChannelResponse> set;
        private final String idPrefix;
        private List<String> built = List.of();

        ResponseGrid(
                Supplier<List<String>> channels,
                Function<String, ChannelResponse> get,
                BiConsumer<String, ChannelResponse> set,
                String idPrefix) {
            super("es.collider.responses", false);
            this.channels = channels;
            this.get = get;
            this.set = set;
            this.idPrefix = idPrefix;
            setTips("es.collider.responses.tips");
            rebuild(channels.get());
        }

        @Override
        public void screenTick() {
            super.screenTick();
            List<String> now = channels.get();
            if (!now.equals(built)) {
                rebuild(now);
            }
        }

        private void rebuild(List<String> now) {
            removeAllConfigurators();
            for (String each : now) {
                addConfigurator(row(each));
            }
            built = List.copyOf(now);
        }

        private Configurator row(String channel) {
            ToggleSelectorConfigurator<ChannelResponse> row = new ToggleSelectorConfigurator<>(
                    channelLabel(channel),
                    () -> get.apply(channel),
                    value -> set.accept(channel, value),
                    ChannelResponse.OVERLAP,
                    true,
                    CHOICES,
                    value -> "es.collision.response." + value.name().toLowerCase(Locale.ROOT),
                    value -> new TextTexture(
                            "es.collision.response." + value.name().toLowerCase(Locale.ROOT) + ".short"));
            // a longer name rolls on hover rather than pushing its row's toggles out of line (a
            // configurator's label sizes itself to its text — adaptive width — which wins over any
            // width set on it, so that is turned off first)
            row.label.textStyle(style -> {
                style.adaptiveWidth(false);
                style.textWrap(TextWrap.HOVER_ROLL);
            });
            row.label.layout(layout -> layout.width(RESPONSE_LABEL_WIDTH));
            row.label.setOverflowVisible(false);
            String rowId = idPrefix + channelPath(channel);
            row.setId(rowId);
            for (int i = 0; i < CHOICES.size(); i++) {
                row.toggles.get(i).setId(rowId + "_" + CHOICES.get(i).name().toLowerCase(Locale.ROOT));
            }
            return row;
        }
    }

    /** How wide every channel's name is in the response grid, so the toggles form columns. */
    private static final float RESPONSE_LABEL_WIDTH = 64f;

    /** A shipped channel's name through the lang file; a mod's channel as its id. */
    public static String channelLabel(String channel) {
        return channel.startsWith("es:") ? "es.collision.channel." + channel.substring(3) : channel;
    }

    /** A channel as a piece of an element id: {@code attack} for a shipped one, {@code mymod_magic} otherwise. */
    public static String channelPath(String channel) {
        return channel.startsWith("es:") ? channel.substring(3) : channel.replace(':', '_');
    }

    // ---- being in a world ----

    /** Null until this collider has a body to be part of and a level to be in. */
    @Nullable
    private transient CollisionWorld.Volume volume;
    /** The level {@link #volume} belongs to, so a body that changed dimension is rebuilt rather than lost. */
    @Nullable
    private transient Level registeredIn;
    /** The filter {@link #volume} was made with — a change remakes the volume. */
    private transient long registeredChannel;

    private transient long registeredMask;
    /** The per-axis scale {@link #volume} was made at — zero before it was made. */
    private final transient Vector3f registeredScale = new Vector3f();
    /** The shape {@link #volume} was made with: the authored one at {@link #registeredScale}. */
    private final transient EsShape placedShape = new EsShape();
    /** The world itself, by identity: a level's world can be closed and a new one made for it (a backend swapped). */
    @Nullable
    private transient CollisionWorld registeredWorld;
    /** The shape the volume was made with — edited in place, it has to be made again. */
    private final transient EsShape registeredShape = new EsShape();

    private final transient Matrix4f world = new Matrix4f();
    /**
     * Where the last tick's placement was measured from — the tree's own place in the level, so that {@link #position}
     * is a few blocks in a float however far out the tree stands.
     */
    private final transient Vector3d placedOrigin = new Vector3d();

    private final transient Vector3f position = new Vector3f();
    private final transient Quaternionf orientation = new Quaternionf();
    private final transient Matrix4f local = new Matrix4f();
    private final transient Quaternionf localTurn = new Quaternionf();
    /** What was last handed to the backend, in the level, so a volume that has not moved costs no native call. */
    private final transient Vector3d writtenPosition = new Vector3d(Double.NaN, Double.NaN, Double.NaN);

    private final transient Quaternionf writtenOrientation = new Quaternionf();

    /**
     * Follows the object, every tick, on both sides — the placement everything else agrees with.
     */
    @Override
    public void updateTick(float deltaSeconds) {
        Level level = level();
        if (level == null || !live()) {
            release();
            return;
        }
        place(level);
        updateOverlaps();
    }

    /**
     * In the level where its object is now, before its body's first tick, or wherever that has been put without one
     * ({@code ESLevelRuntime.standBy}): found, hit, stood on and built on. What it overlaps it finds out in a tick.
     */
    public void standInLevel() {
        Level level = level();
        if (level != null && live()) {
            place(level);
        }
    }

    private void place(Level level) {
        ensureVolume(level);
        writeTransform();
        placeSolid(level);
        syncSurface(level);
        syncRoof(level);
        drawnThisFrame = false; // a frame that does not work it out again draws where the tick put it
        drawnWanted = false;
        syncPart(level);
    }

    // ---- the solid shape: physics on, no rigid body over it ----

    /** One tick of the level's physics: what a solid is driven over. */
    private static final float TICK_SECONDS = 1 / 20f;
    /** Further than this in a tick is a teleport, not a sweep — as a ragdoll's bodies are carried (doc 56 §20.7) */
    private static final double TELEPORT_DISTANCE = 8;

    @Nullable
    private transient CollisionBackend.Solid solid;

    @Nullable
    private transient CollisionWorld solidWorld;

    private transient long solidCategory;
    private transient long solidMask;
    private final transient EsShape solidShape = new EsShape();
    /** Where the solid was last driven, in the level; NaN before it was placed */
    private final transient Vector3d solidAt = new Vector3d(Double.NaN, Double.NaN, Double.NaN);

    private final transient Matrix4f solidFrame = new Matrix4f();
    private final transient Vector3d solidOrigin = new Vector3d();
    private final transient Vector3f solidPosition = new Vector3f();
    private final transient Quaternionf solidTurn = new Quaternionf();

    /**
     * Drives the solid shape to where the object is — by velocity, so what it meets on the way is pushed — or takes it
     * out: physics off, its body out of collision, nowhere honest to be, or a filter that bumps into nothing.
     */
    private void placeSolid(Level level) {
        // the switch first: every hurt box asks this each tick, and a query-only one should cost nothing more;
        // and one a rigid body is made of is a shape of that body (doc 56 §21.7 #1)
        if (!isPhysicsCollisionEnabled()
                || !Body.enabled(host())
                || RigidBodyComponent.holding(this) != null
                || (shape.kind == EsShape.Kind.MESH && shape.collisionMesh == null)
                || (shape.hullOfMesh() && shape.meshHull == null)) {
            dropSolid();
            return;
        }
        long category = PhysicsCategories.category(objectType());
        long mask = PhysicsCategories.mask(responses());
        if (category == 0L || mask == 0L) {
            dropSolid();
            return;
        }
        if (!placeInWorld(solidFrame, 1f, solidOrigin)) {
            if (solid != null) {
                solid.setEnabled(false);
            }
            solidAt.set(Double.NaN);
            return;
        }
        solidFrame.getTranslation(solidPosition);
        Rotations.of(solidFrame, solidTurn);
        if (solidTurn.lengthSquared() > 1.0E-12f) {
            solidTurn.normalize();
        }
        if (!finite(solidPosition) || !finite(solidTurn)) {
            if (solid != null) {
                solid.setEnabled(false);
            }
            solidAt.set(Double.NaN);
            return;
        }
        CollisionWorld world = CollisionWorld.of(level);
        EsShape want = placedShape();
        if (solid == null
                || solidWorld != world
                || solidCategory != category
                || solidMask != mask
                || !want.sameAs(solidShape)) {
            dropSolid();
            solid = world.addSolid(want, category, mask, host());
            if (solid == null) {
                return;
            }
            solidWorld = world;
            solidCategory = category;
            solidMask = mask;
            want.scaled(1f, solidShape);
        }
        solid.setCanCharacterStepUpOn(canCharacterStepUpOn);
        double x = solidOrigin.x + solidPosition.x;
        double y = solidOrigin.y + solidPosition.y;
        double z = solidOrigin.z + solidPosition.z;
        if (!solidTeleported && x == solidAt.x && y == solidAt.y && z == solidAt.z && solidTurn.equals(solidAtTurn)) {
            // where it was last put and switched on: nothing new to say. A kinematic one is not driven, its last move's
            // speed is taken off after the step and it is left to sleep. A level's thousands of still solids, each told
            // to stay every tick, were most of what they cost (doc 81 §6.4)
            return;
        }
        if (solidTeleported || !(solidAt.distanceSquared(x, y, z) <= TELEPORT_DISTANCE * TELEPORT_DISTANCE)) {
            solid.teleport(x, y, z, solidTurn);
        } else {
            solid.moveTo(x, y, z, solidTurn, TICK_SECONDS);
        }
        solidTeleported = false;
        solid.setEnabled(true);
        solidAt.set(x, y, z);
        solidAtTurn.set(solidTurn);
    }

    /** How the solid was last turned, beside {@link #solidAt}. */
    private final transient Quaternionf solidAtTurn = new Quaternionf();

    /** The object was teleported since the solid was last placed: it is put there next, not driven there. */
    private transient boolean solidTeleported;

    /**
     * The solid shape is put where its object went at its next placing, not driven through what lay between.
     *
     * @implNote Unreal's {@code SetBodyTransform} with {@code TeleportPhysics}.
     */
    @Override
    public void onTeleported() {
        solidTeleported = true;
    }

    /**
     * This volume's matrix in the level, measured from its tree's place there (written into {@code origin}); false with
     * nowhere honest to be. What a rigid body makes its shape of.
     */
    public boolean levelPlace(Matrix4f dest, Vector3d origin) {
        return placeInWorld(dest, 1f, origin);
    }

    /** Whether it weighs in a rigid body made of it — Unreal's shape element's Contribute To Mass. */
    public boolean contributesToMass() {
        return contributeToMass;
    }

    public CanBeCharacterBase canCharacterStepUpOn() {
        return canCharacterStepUpOn;
    }

    public void setCanCharacterStepUpOn(CanBeCharacterBase stepUpOn) {
        if (stepUpOn != null) {
            canCharacterStepUpOn = stepUpOn;
        }
    }

    public boolean isBuildable() {
        return buildable;
    }

    /** Takes hold at its next tick; turned off, what it held drops a second later. */
    public void setBuildable(boolean buildable) {
        this.buildable = buildable;
    }

    // ---- as the faces of blocks (doc 83) ----

    /** Where it stands among its level's buildable surfaces; null when it is not one now. */
    @Nullable
    private transient BuildableSurfaces.Entry surfaceEntry;

    @Nullable
    BuildableSurfaces.Entry surfaceEntry() {
        return surfaceEntry;
    }

    private void syncSurface(Level level) {
        Entity host = host();
        // a shape of a rigid body moves with the body, which a block cannot follow
        if (!buildable
                || !inWorld
                || host == null
                || !BuildableSurfaces.blocksAim(this)
                || RigidBodyComponent.holding(this) != null) {
            leaveSurfaces(true);
            return;
        }
        surfaceEntry = BuildableSurfaces.place(
                surfaceEntry, this, level, host, writtenPosition, writtenOrientation, placedShape());
    }

    /** {@code gone}: it is no longer a surface (what it held drops); otherwise only away with its entity. */
    private void leaveSurfaces(boolean gone) {
        if (surfaceEntry != null) {
            BuildableSurfaces.remove(surfaceEntry, gone);
            surfaceEntry = null;
        }
    }

    // ---- as a roof to the weather (doc 83 §13) ----

    @Nullable
    private transient WeatherRoofs.Entry roofEntry;

    @Nullable
    WeatherRoofs.Entry roofEntry() {
        return roofEntry;
    }

    private void syncRoof(Level level) {
        Entity host = host();
        // a rigid body's shapes too, unlike a surface's: nothing hangs on a roof, so it may move every tick
        if (!inWorld || host == null || !WeatherRoofs.isRoof(this, host)) {
            leaveRoofs();
            return;
        }
        roofEntry = WeatherRoofs.place(roofEntry, level, host, writtenPosition, writtenOrientation, placedShape());
    }

    private void leaveRoofs() {
        if (roofEntry != null) {
            WeatherRoofs.remove(roofEntry);
            roofEntry = null;
        }
    }

    /** Whether the solid shape is in the level's physics now. */
    public boolean hasSolid() {
        return solid != null && !Double.isNaN(solidAt.x);
    }

    /** Where the physics has the solid shape now, in the level; NaN with none. */
    public Vector3d solidPosition(Vector3d dest) {
        return solid == null ? dest.set(Double.NaN) : solid.position(dest);
    }

    private void dropSolid() {
        if (solid != null) {
            solid.close();
            solid = null;
        }
        solidWorld = null;
        solidAt.set(Double.NaN);
    }

    /**
     * Who is in this volume now, and who stopped being — Unreal's {@code UpdateOverlaps}: an overlap of this volume's
     * own shape and profile, kept to the things that also report overlaps and that the two sides agree to overlap
     * rather than block (Unreal: {@code bIgnoreBlocks}).
     *
     * <p>The early return matters as much as the rest: a volume switched off, out of its pose or with its events off
     * ends everything it was holding, as Unreal's else branch there ends every overlap in case its overlap events were
     * just turned off.
     */
    private void updateOverlaps() {
        if (!reportsOverlaps()) {
            endAllOverlaps();
            return;
        }
        Entity self = host();
        List<Contact> now = new ArrayList<>(2);
        // Not precise-first: Unreal meets every component on its own here, and an entity's body stepping aside the
        // moment one of its blades lights up would end its overlap with every trigger it stands in and begin it again
        // through the blade. Rigid bodies are not pairs: an overlap event is between two entities
        for (OverlapResult found : Collision.overlapVolume(this)
                .ignoreBlocks()
                .world(false)
                .preciseFirst(false)
                .physicsBodies(false)
                .multi()) {
            Entity other = found.entity();
            ColliderComponent otherVolume = found.volume();
            if (other == null) {
                continue;
            }
            if (otherVolume == null ? other == self : !otherVolume.isGeneratingOverlapEvents()) {
                // its own body, never — the body is what the volume rides, not something it meets;
                // and a volume only when it reports too: both sides must, as in Unreal. A body that
                // does not is refused where every begin is asked again (stillThere): switching it off
                // ends its pairs on the spot, so here it can only ever be new.
                continue;
            }
            // the other volume's own ignoring counts too — the pair is both volumes' — and is asked where
            // every begin is asked, in stillThere
            Contact contact = new Contact(self, other, otherVolume);
            if (!now.contains(contact)) {
                now.add(contact);
            }
        }
        // ends before begins, Unreal's order: a body that left one volume and entered another on the
        // same tick must not be counted inside both at once. Gathered first, because a handler may
        // switch this volume off — or another — from inside the event; and only when there is one,
        // because a volume something stands in finds the same pairs tick after tick.
        List<Contact> gone = null;
        for (Contact was : contacts) {
            if (!now.contains(was)) {
                if (gone == null) {
                    gone = new ArrayList<>(2);
                }
                gone.add(was);
            }
        }
        if (gone != null) {
            for (Contact was : gone) {
                if (contacts.contains(was)) {
                    endPair(was);
                }
            }
        }
        for (Contact contact : now) {
            if (!reportsOverlaps()) {
                return; // a begin handler switched it off; the switch already ended what it held
            }
            // and the other side asked again, as Unreal's CanComponentsGenerateOverlap is before every
            // begin: a handler may have switched it off, or removed it, since the query found it
            if (!contacts.contains(contact) && stillThere(contact)) {
                beginPair(contact);
            }
        }
    }

    /**
     * Whether what the query found can still be overlapped — in the world, switched on, reporting, and the two sides
     * still agreeing on Overlap: Unreal's {@code CanComponentsGenerateOverlap}, asked before every begin, because a
     * begin handler before this one may have changed any of it.
     */
    private boolean stillThere(Contact contact) {
        if (contact.other.isRemoved()
                || !Body.enabled(contact.other)
                || ignores(contact.other)
                || ignoresVolume(contact.otherVolume)) {
            return false;
        }
        if (contact.otherVolume == null) {
            if (!Body.generatesOverlapEvents(contact.other)) {
                return false;
            }
            CollisionProfile body = Body.profileOf(contact.other);
            return ChannelResponse.min(
                            responseTo(body.objectType()), body.responses().get(objectType()))
                    == ChannelResponse.OVERLAP;
        }
        ColliderComponent other = contact.otherVolume;
        return other.reportsOverlaps()
                && !other.ignores(host())
                && !other.ignoresVolume(this)
                && ChannelResponse.min(responseTo(other.objectType()), other.responseTo(objectType()))
                        == ChannelResponse.OVERLAP;
    }

    /**
     * Whether this volume notices overlaps at all right now. Not private only so that the debugger's reading
     * ({@link ColliderReading}) can say "overlap events on, and noticing nothing" instead of working the
     * answer out a second way.
     */
    boolean reportsOverlaps() {
        return isGeneratingOverlapEvents() && isQueryCollisionEnabled() && inWorld && live() && Body.enabled(host());
    }

    /** The game time this volume last began an overlap, for F3+B's flash; never, until it has. */
    private transient long overlapBeganAt = Long.MIN_VALUE;

    public long overlapBeganAt() {
        return overlapBeganAt;
    }

    /** Counts a pair for {@code /es collision stats}, and marks the time of a begin. */
    private void noteOverlap(boolean begun) {
        Level level = level();
        CollisionWorld world = level == null ? null : CollisionWorld.existing(level);
        if (world != null) {
            world.countOverlap(begun);
        }
        if (begun && level != null) {
            overlapBeganAt = level.getGameTime();
        }
    }

    /**
     * Opens a pair — Unreal's {@code BeginComponentOverlap}: written into both volumes' lists and counted, the
     * component events sent to both, then the entity-level ones when this made the two entities overlap and they still
     * do once those handlers are done. Counted before anybody is told; see {@link OverlapLedger} on why the order
     * matters.
     */
    private void beginPair(Contact contact) {
        Entity self = contact.self;
        ColliderComponent otherVolume = contact.otherVolume;
        OverlapLedger counted = OverlapLedger.of(level());
        noteOverlap(true);
        if (otherVolume != null) {
            otherVolume.overlapBeganAt = overlapBeganAt;
        }
        contacts.add(contact);
        ledger = counted;
        if (otherVolume != null && self != null) {
            otherVolume.contacts.add(new Contact(contact.other, self, this));
            otherVolume.ledger = counted;
        }
        if (counted != null && self != null) {
            counted.holds(this);
            if (otherVolume != null) {
                counted.holds(otherVolume);
            }
            counted.pairBegan(self, contact.other);
        }
        OverlapLedger.Ends ends = endsOf(contact);
        boolean telling = counted != null && counted.beginTelling(ends);
        try {
            sendComponentEvent(new Overlap(this, self, contact.other, otherVolume), true);
            if (otherVolume != null && self != null) {
                otherVolume.sendComponentEvent(new Overlap(otherVolume, contact.other, self, this), true);
            }
            if (counted != null && self != null && counted.announce(self, contact.other)) {
                sendEntityEvent(self, contact.other, true);
            }
        } finally {
            if (telling) {
                counted.doneTelling(ends);
            }
        }
    }

    /** The two ends of a pair as this volume holds it — the other volume, or the body it met. */
    private OverlapLedger.Ends endsOf(Contact contact) {
        return new OverlapLedger.Ends(this, contact.otherVolume != null ? contact.otherVolume : contact.other);
    }

    /** Closes a pair — Unreal's {@code EndComponentOverlap}, in the same order as the begin. */
    private void endPair(Contact contact) {
        Entity self = contact.self;
        ColliderComponent otherVolume = contact.otherVolume;
        OverlapLedger counted = ledger;
        noteOverlap(false);
        contacts.remove(contact);
        if (otherVolume != null) {
            otherVolume.contacts.removeIf(mirror -> mirror.otherVolume == this);
        }
        boolean lastAnnounced = false;
        if (counted != null && self != null) {
            if (contacts.isEmpty()) {
                counted.released(this);
            }
            if (otherVolume != null && otherVolume.contacts.isEmpty()) {
                counted.released(otherVolume);
            }
            lastAnnounced = counted.pairEnded(self, contact.other);
        }
        boolean entityLevel = lastAnnounced;
        Runnable tell = () -> {
            sendComponentEvent(new Overlap(this, self, contact.other, otherVolume), false);
            if (otherVolume != null && self != null) {
                otherVolume.sendComponentEvent(new Overlap(otherVolume, contact.other, self, this), false);
            }
            if (entityLevel) {
                sendEntityEvent(self, contact.other, false);
            }
        };
        // the counts are already taken back; only the telling waits, if the Begin is still being told
        if (counted == null || !counted.holdEnd(endsOf(contact), tell)) {
            tell.run();
        }
    }

    /** The volume's own delegates, its entity's volume-level ones, then the bus. */
    private void sendComponentEvent(Overlap overlap, boolean begin) {
        (begin ? beginOverlap : endOverlap).broadcast(overlap);
        BodyEvents events = Body.events(overlap.self());
        if (events != null) {
            (begin ? events.componentBeginOverlap : events.componentEndOverlap).broadcast(overlap);
        }
        BodyEvents.post(begin ? new VolumeOverlapEvent.Begin(overlap) : new VolumeOverlapEvent.End(overlap));
    }

    /** Unreal's {@code OnActorBegin/EndOverlap}, to both entities, each first in its own. */
    private static void sendEntityEvent(Entity a, Entity b, boolean begin) {
        sendEntityEvent(new Overlap(null, a, b, null), begin);
        sendEntityEvent(new Overlap(null, b, a, null), begin);
    }

    private static void sendEntityEvent(Overlap overlap, boolean begin) {
        BodyEvents events = Body.events(overlap.self());
        if (events != null) {
            (begin ? events.beginOverlap : events.endOverlap).broadcast(overlap);
        }
        BodyEvents.post(begin ? new VolumeOverlapEvent.Begin(overlap) : new VolumeOverlapEvent.End(overlap));
    }

    /** Ends every overlap this volume is holding — both halves of each pair. */
    private void endAllOverlaps() {
        for (Contact contact : List.copyOf(contacts)) {
            if (contacts.contains(contact)) {
                endPair(contact);
            }
        }
    }

    /**
     * Out of the world until the next tick places it again — for an entity its level stopped tracking without removing
     * it: it does not tick, so its volumes would otherwise stay where it was, to be found there by every trigger and
     * every attack until it is tracked again.
     */
    public void leaveWorld() {
        if (volume != null) {
            volume.setEnabled(false);
        }
        boolean wasInWorld = inWorld;
        inWorld = false;
        outOfWorld = OutOfWorld.UNTRACKED;
        // away, not gone: an unloading chunk's entities come this way first, and what hangs on them stays
        leaveSurfaces(false);
        leaveRoofs();
        endAllOverlaps();
        // its part too: left standing in the level's part table, an explosion there hurt the host through it
        dropPart();
        // and its solid: nothing drives it while the entity is untracked
        if (solid != null) {
            solid.setEnabled(false);
        }
        solidAt.set(Double.NaN);
        if (wasInWorld) {
            Body.volumesChanged(host());
        }
    }

    /**
     * Ends the pairs {@code entity} is part of — its body, one of its volumes, or this volume riding
     * it. What {@link OverlapLedger#endEverythingWith} calls on every volume holding a pair.
     */
    void endContactsWith(Entity entity) {
        for (Contact contact : List.copyOf(contacts)) {
            if ((contact.self == entity || contact.other == entity) && contacts.contains(contact)) {
                endPair(contact);
            }
        }
    }

    /** Ends the pairs this volume holds with {@code entity}'s body — not with its volumes. */
    void endContactsWithBody(Entity entity) {
        for (Contact contact : List.copyOf(contacts)) {
            if (contact.other == entity && contact.otherVolume == null && contacts.contains(contact)) {
                endPair(contact);
            }
        }
    }

    /**
     * Works out where the volume is being drawn — the client only, between ticks, so a debug outline sits on the model
     * ({@link #drawnPositionAbsolute}).
     *
     * <p>Into fields of its own, never the collision world: that is the tick's. Written here, every volume sat at a
     * render-interpolated pose between a frame and the next tick, and whatever ticked before it on the client (a
     * trigger's overlaps, a window's sweep) met it somewhere the server's copy never was, and began and ended overlaps
     * the server did not.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        // worked out when first asked this frame, not here: only an outline asks, and a level-sized prop's thousands of
        // volumes worked out every frame were a third of the frame with nothing drawn
        drawnThisFrame = false;
        drawnWanted = true;
    }

    /** This frame's place, worked out if this frame has not yet — see {@link #updateFrame}. */
    private void workOutDrawn() {
        if (!drawnWanted) {
            return;
        }
        drawnWanted = false;
        // switched on is enough, in the world or not: a volume the tick could not place is still drawn where it is,
        // never where the last placement left it, which froze a blade's outline in the air at the end of every swing.
        // Switched off is never drawn, so it is never worked out
        drawnThisFrame = isCollisionEnabled() && placeInWorld(world, FrameTime.partialTicks(), drawnOrigin);
        if (drawnThisFrame) {
            world.getTranslation(drawnPosition);
            Rotations.of(world, drawnOrientation);
            if (drawnOrientation.lengthSquared() > 1.0E-12f) {
                drawnOrientation.normalize();
            }
            drawnThisFrame = finite(drawnPosition) && finite(drawnOrientation);
        }
    }

    private transient boolean drawnThisFrame;
    /** A frame has begun whose place has not been worked out yet. */
    private transient boolean drawnWanted;

    private final transient Vector3d drawnOrigin = new Vector3d();
    private final transient Vector3f drawnPosition = new Vector3f();
    private final transient Quaternionf drawnOrientation = new Quaternionf();

    /**
     * Whether there is an honest place to draw this volume: this frame worked one out, or the tick put it in the world.
     * Neither, and the only place left is the last placement — somewhere the volume was, not where it is.
     */
    public boolean hasDrawnPlace() {
        workOutDrawn();
        return drawnThisFrame || inWorld;
    }

    /**
     * Where this volume is drawn this frame, in the level — its tick placement moved along to the frame's partial
     * tick, as the model is; where the last tick put it on a frame that did not work it out.
     */
    public Vec3 drawnPositionAbsolute() {
        workOutDrawn();
        if (!drawnThisFrame) {
            return worldPositionAbsolute();
        }
        return new Vec3(
                drawnOrigin.x + drawnPosition.x, drawnOrigin.y + drawnPosition.y, drawnOrigin.z + drawnPosition.z);
    }

    /** How it is turned where it is drawn — see {@link #drawnPositionAbsolute()}. Live and reused. */
    public Quaternionf drawnRotation() {
        workOutDrawn();
        return drawnThisFrame ? drawnOrientation : orientation;
    }

    /**
     * Puts this volume where it belongs right now, before somebody asks it a question: a collider ticks after the
     * animation that moves it, and the things that ask it questions run earlier. Unconditional: a stamp keyed on game
     * time does not advance in a hand-driven test.
     */
    public void syncNow() {
        Level level = level();
        if (level == null) {
            return;
        }
        if (!live()) {
            release();
            return;
        }
        ensureVolume(level);
        writeTransform();
        // a blast's gate reads the roofs' table: it has to agree with where the volume now is
        syncRoof(level);
    }

    /**
     * Makes sure there is a volume, and that its filter is the one the component says: category = its
     * object type, mask = every channel it does not ignore. The filter is fixed when a volume is made,
     * so a change remakes it.
     */
    private void ensureVolume(Level level) {
        long wantChannel = objectTypeBit();
        long wantMask = responses().anyMask();
        if (wantMask == 0L) {
            // ignoring every channel is not "found by nothing": an object-type query does not ask responses, as in
            // Unreal. Box3D wants a bit of the mask either way, so this one takes every query natively and the
            // responses turn the channel queries away (CollisionQuery.agree)
            wantMask = ~0L;
        }
        if (!resolveMesh()) {
            release();
            // after release, as for an unknown object type below
            outOfWorld = OutOfWorld.NO_MESH;
            return;
        }
        CollisionWorld world = CollisionWorld.of(level);
        Vector3f wantScale = worldScale(new Vector3f());
        boolean sameScale = registeredScale.x > 0f
                && close(wantScale.x, registeredScale.x)
                && close(wantScale.y, registeredScale.y)
                && close(wantScale.z, registeredScale.z);
        // a dead volume is kept only where no volume can be made: one from a write on the wrong thread
        // would otherwise stand for this collider for good
        boolean sameWorld = volume != null
                && registeredWorld == world
                && registeredIn == level
                && (!volume.isDead() || !world.canHold());
        if (sameWorld
                && registeredChannel == wantChannel
                && registeredMask == wantMask
                && sameScale
                && shape.sameAs(registeredShape)) {
            return;
        }
        if (wantChannel == 0L) {
            release();
            // after release, which says "not running": placeOrRemove leaves a missing volume's reason alone
            outOfWorld = OutOfWorld.UNKNOWN_OBJECT_TYPE;
            WarnOnce.warn(
                    "collider-channel-" + channel,
                    "collider's object type '{}' is not a registered channel — it will never "
                            + "be found. Registered: {}",
                    channel,
                    CollisionChannels.ids());
            return;
        }
        if (sameWorld) {
            // made again, not released: in the same world its pairs are still this volume's, and this tick's overlap
            // update keeps the ones it still meets and ends the rest — Unreal's UpdateOverlaps after a settings change
            // (OnComponentCollisionSettingsChanged). Released here, every pair ended and began again whenever a bone's
            // scale moved: every tick
            volume.close();
        } else {
            release();
        }
        volume = world.add(shape.scaled(wantScale, new EsShape()), wantChannel, wantMask, this);
        registeredIn = level;
        registeredWorld = world;
        registeredChannel = wantChannel;
        registeredMask = wantMask;
        registeredScale.set(wantScale);
        shape.scaled(wantScale, placedShape);
        rayShape = null;
        rayShapeMade = false;
        shape.scaled(1f, registeredShape);
        writtenPosition.set(Double.NaN, Double.NaN, Double.NaN);
        Body.volumesChanged(host());
    }

    /**
     * The triangles a mesh collider stands on, looked up now: what the editor's outline draws before anything has
     * placed the volume. Null for any other kind, or a mesh this side cannot read. A convex collider naming a mesh has
     * the mesh's hull put on its shape by the same look-up ({@link EsShape#meshHull}).
     */
    @Nullable
    public CollisionMesh meshTriangles() {
        resolveMesh();
        return shape.collisionMesh;
    }

    /**
     * A mesh collider's triangles from its tree's library, or the hull of them for a convex one naming a mesh, looked up
     * once per mesh, tree and {@code /es reload}, as a mesh renderer looks up its mesh. Asked of the library every
     * tick, an imported scene's 1700 mesh colliders, each naming its own mesh, were two file stats each a tick on each
     * side, 70 ms a tick. Unresolved, it is asked again on {@link AssetRetry}'s back-off. False for a mesh this side has
     * none for, or a hull of a mesh that spans no volume.
     */
    private boolean resolveMesh() {
        boolean hull = shape.hullOfMesh();
        if (shape.kind != EsShape.Kind.MESH && !hull) {
            shape.collisionMesh = null;
            shape.meshHull = null;
            return true;
        }
        PrefabInstance tree = tree();
        String ref = shape.mesh.ref();
        int generation = ESAssets.reloadGeneration();
        boolean same = tree == meshTree && ref.equals(meshRef) && generation == meshGeneration;
        if (!same) {
            meshTree = tree;
            meshRef = ref;
            meshGeneration = generation;
            meshFound = null;
            meshRetry.reset();
        }
        if (meshFound == null && !meshRetry.waiting()) {
            meshFound = tree == null || ref.isEmpty() ? null : tree.assets().get(ESAssetKinds.COLLISION_MESH, ref);
            if (meshFound != null) {
                meshRetry.resolved();
            } else {
                meshRetry.failed();
                if (!ref.isEmpty()) {
                    WarnOnce.warn(
                            "mesh-collider-no-triangles:" + ref,
                            "A collider names mesh '{}', which this side cannot read — it stands nowhere. A"
                                    + " dedicated server needs the mesh's file shipped to it, as it does a prefab's",
                            ref);
                }
            }
        }
        if (!hull) {
            shape.meshHull = null;
            shape.collisionMesh = meshFound;
            return meshFound != null;
        }
        shape.collisionMesh = null;
        shape.meshHull = meshFound == null ? null : meshFound.hull();
        if (meshFound != null && shape.meshHull == null) {
            WarnOnce.warn(
                    "hull-collider-flat-mesh:" + ref,
                    "A convex collider wraps mesh '{}', which is flat: there is no hull around it, and it stands"
                            + " nowhere — a mesh collider stands on a flat mesh",
                    ref);
        }
        return shape.meshHull != null;
    }

    @Nullable
    private PrefabInstance meshTree;

    private String meshRef = "";
    private int meshGeneration = -1;

    @Nullable
    private CollisionMesh meshFound;

    private final AssetRetry meshRetry = new AssetRetry();

    /**
     * How much bigger this volume is than the numbers on it, along each of its own axes: the object's chain times the
     * mount's scale, measured through the collider's own rotation, the length each of the shape's axes comes out at in
     * the world. Unreal's {@code GetComponentTransform().GetScale3D()} under the rules of
     * {@link EsShape#scaled(org.joml.Vector3fc, EsShape)}: a box is stretched along the axis it is stretched along, and
     * a sphere or a capsule stays one.
     *
     * <p>Per axis because it used to be one number, the largest axis ("uniform, because a physics shape is"): a box
     * scaled (1, 2.2, 1.3) into a blade went into the world as a cube 2.2 times the size, while the editor drew the
     * blade, and volumes ahead of and beside the blade were hit.
     *
     * <p>A shear (a non-uniform scale above a rotated child) cannot be a box, and comes out as the box its axes'
     * lengths describe, as Unreal's transforms, which carry no shear, have it.
     */
    public Vector3f worldScale(Vector3f dest) {
        Matrix4f frame = new Matrix4f();
        if (placement != null) {
            // the bone's own scale, which is the host's and the rig's: the shape is sized in the rig's units
            if (!placement.place(frame, 1f, 0, 0, 0)) {
                return dest.set(1f);
            }
        } else {
            ESObject owner = owner();
            if (owner == null) {
                return dest.set(1f);
            }
            PrefabInstance tree = tree();
            frame.scaling(tree == null ? 1f : tree.hostScale())
                    .mul(owner.transform().localToWorld());
        }
        return axisScales(frame.rotate(turn(new Quaternionf())), dest);
    }

    /** The collider's own rotation, in the order the runtime composes it — YXZ. */
    private Quaternionf turn(Quaternionf dest) {
        return dest.identity()
                .rotateY((float) Math.toRadians(rotation.y))
                .rotateX((float) Math.toRadians(rotation.x))
                .rotateZ((float) Math.toRadians(rotation.z));
    }

    private static boolean close(float want, float had) {
        return Math.abs(want - had) <= had * 1.0E-3f;
    }

    /**
     * The shape as it is in the world right now, written into {@code dest}. A mesh's hull is looked up first: a rigid
     * body asks this of a collider before the collider's own tick has placed it.
     */
    public EsShape worldShape(EsShape dest) {
        resolveHull();
        return shape.scaled(worldScale(new Vector3f()), dest);
    }

    /** Looks up the mesh a hull is made of, once it is there; nothing for any other shape. */
    public void resolveHull() {
        if (shape.hullOfMesh()) {
            resolveMesh();
        }
    }

    /**
     * The shape the volume in the world was made with — {@link #worldShape} as of its last placing; the
     * authored shape before there was one. Live: read, not kept.
     */
    public EsShape placedShape() {
        return registeredScale.x > 0f ? placedShape : shape;
    }

    @Nullable
    private transient RayShape rayShape;

    private transient boolean rayShapeMade;

    /**
     * The volume as a ray meets it, where it was last put (doc 83 §14.4); null with no volume in the world or a shape
     * not ready to answer — ask the world then.
     */
    @Nullable
    RayShape.Placed placedRayShape() {
        if (!inWorld || registeredScale.x <= 0f || !Double.isFinite(writtenPosition.x)) {
            return null;
        }
        if (!rayShapeMade) {
            rayShape = RayShape.of(placedShape);
            rayShapeMade = true;
        }
        RayShape made = rayShape;
        return made == null || !made.ready() ? null : RayShape.at(made, writtenPosition, writtenOrientation);
    }

    /**
     * The length each axis of {@code matrix} comes out at — its columns' — kept to a size: not a number
     * reads as 1, and nothing collapses below a ten-thousandth.
     */
    public static Vector3f axisScales(Matrix4f matrix, Vector3f dest) {
        return dest.set(
                axis(matrix.m00(), matrix.m01(), matrix.m02()),
                axis(matrix.m10(), matrix.m11(), matrix.m12()),
                axis(matrix.m20(), matrix.m21(), matrix.m22()));
    }

    private static float axis(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return Float.isFinite(length) ? Math.max(length, 1.0E-4f) : 1f;
    }

    /** The largest axis of a matrix's scale. */
    public static float uniformScale(Matrix4f matrix) {
        float x = (float)
                Math.sqrt(matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01() + matrix.m02() * matrix.m02());
        float y = (float)
                Math.sqrt(matrix.m10() * matrix.m10() + matrix.m11() * matrix.m11() + matrix.m12() * matrix.m12());
        float z = (float)
                Math.sqrt(matrix.m20() * matrix.m20() + matrix.m21() * matrix.m21() + matrix.m22() * matrix.m22());
        float largest = Math.max(x, Math.max(y, z));
        return Float.isFinite(largest) && largest > 1.0E-4f ? largest : 1f;
    }

    /** Computes this collider's place at the tick and writes it, or takes the volume out of the world. */
    private void writeTransform() {
        boolean wasInWorld = inWorld;
        placeOrRemove();
        if (wasInWorld != inWorld) {
            Body.volumesChanged(host());
        }
    }

    private void placeOrRemove() {
        // a dead volume too: counted as in the world, a body would step aside for volumes nothing can find, and a
        // machine without a backend could hit no body of ours at all (doc 41 §3.4)
        if (volume == null || volume.isDead()) {
            inWorld = false;
            // no volume at all: ensureVolume let it go and said why (an object type nobody registered)
            if (volume != null) {
                outOfWorld = OutOfWorld.NO_BACKEND;
            }
            return;
        }
        // the switch is asked first and apart from the reasons below: "turned off" and "nowhere honest
        // to be" are different facts, and folding them would turn a volume back on when its pose returns
        boolean on = isQueryCollisionEnabled();
        if (!on || !Body.enabled(host())) {
            volume.setEnabled(false);
            inWorld = false;
            outOfWorld = on ? OutOfWorld.BODY_OFF : OutOfWorld.SWITCHED_OFF;
            return;
        }
        if (!placeInWorld(world, 1f, placedOrigin)) {
            volume.setEnabled(false);
            inWorld = false;
            // only the pose can refuse here: both callers return before this without a level, and with one there is a
            // tree and something to follow; so it is a bone with no pose, and needs no second look to say so
            outOfWorld = OutOfWorld.NO_POSE;
            return;
        }
        world.getTranslation(position);
        // read for a scale, then normalised: an imported model carries a scale, and Box3D asserts on
        // a quaternion that is not unit length
        Rotations.of(world, orientation);
        if (orientation.lengthSquared() > 1.0E-12f) {
            orientation.normalize();
        }
        if (!finite(position) || !finite(orientation)) {
            WarnOnce.warn(
                    "collider-nan",
                    "a collider's transform came out not-a-number and "
                            + "the volume was taken out of the world for this frame");
            volume.setEnabled(false);
            inWorld = false;
            outOfWorld = OutOfWorld.NOT_A_NUMBER;
            return;
        }
        double x = placedOrigin.x + position.x;
        double y = placedOrigin.y + position.y;
        double z = placedOrigin.z + position.z;
        // not moved, not written: the native write is the biggest cost this layer has (doc 41 §13.1), and a volume
        // standing still (a trigger, a body at rest) would otherwise pay it every tick. `!(… <=)` so that the NaN a new
        // volume's written position is reset to forces the write: a volume made again in place is still in the world
        if (!inWorld
                || !(writtenPosition.distanceSquared(x, y, z) <= 1.0E-10)
                || Math.abs(writtenOrientation.dot(orientation)) < 1f - 1.0E-9f) {
            volume.setTransform(x, y, z, orientation);
            writtenPosition.set(x, y, z);
            writtenOrientation.set(orientation);
        }
        volume.setEnabled(true);
        inWorld = true;
    }

    /** The part standing for this volume in the level's entity scan, or null — see {@link #exposePartEntity}. */
    @Nullable
    private transient ColliderPartEntity part;

    /**
     * Keeps the part in step with the flag, the shape and the place — on the server only: the parts
     * table is the server level's, and a client part would only take an entity id.
     */
    private void syncPart(Level level) {
        Entity host = host();
        // not a mesh's: a part is its bounding box, which for a floor is the room
        boolean wanted =
                exposePartEntity && shape.canQuery() && isActive() && inWorld && host != null && !level.isClientSide();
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
        return Float.isFinite(q.x) && Float.isFinite(q.y) && Float.isFinite(q.z) && Float.isFinite(q.w);
    }

    /**
     * This collider's matrix measured from {@code origin} — its tree's place in the level, written there, since a float
     * measured from the level's zero is a block out far from spawn — or false when it has nowhere honest to be.
     */
    private boolean placeInWorld(Matrix4f dest, float partialTicks, Vector3d origin) {
        ESObject owner = owner();
        PrefabInstance tree = tree();
        if (tree == null || tree.level() == null || owner == null && placement == null) {
            return false;
        }
        if (owner != null
                && owner.transform().isBoundToJoint()
                && !owner.transform().isDrivenByPose()) {
            return false; // a reference pose is a matrix, not a place
        }
        Vec3 at = tree.levelOrigin(partialTicks);
        if (placement != null) {
            if (!placement.place(dest, partialTicks, at.x, at.y, at.z)) {
                return false; // the origin kept too: with this one, the last place read as somewhere it never was
            }
        } else {
            owner.levelMatrix(dest, partialTicks, at.x, at.y, at.z);
        }
        origin.set(at.x, at.y, at.z);
        turn(localTurn);
        local.translationRotateScale(
                offset.x, offset.y, offset.z, localTurn.x, localTurn.y, localTurn.z, localTurn.w, 1f, 1f, 1f);
        dest.mul(local);
        return true;
    }

    /**
     * Whether the last placement put this volume in the world. A cached flag, not a native read: the
     * outlines read it from the render thread while the server thread builds and tears down bodies.
     */
    public boolean isInWorld() {
        return inWorld;
    }

    private transient boolean inWorld;

    /**
     * Why a volume is out of the world — what {@link ColliderComponent#isInWorld()} alone cannot say, and the first
     * thing somebody asks of a blade that does not hit. Unreal has no such answer to give: a primitive there is placed
     * wherever its transform says, while one here stays out rather than stand somewhere it is not. Read by the debugger
     * ({@link ColliderReading}); one field store where the volume is taken out.
     */
    public enum OutOfWorld {
        /** It has not been placed since it was made — it has not ticked yet. */
        NOT_PLACED("not placed yet"),
        /**
         * Its component is not running: disabled, destroyed, a carried shape discarded — or its tree is in no
         * level. Taken out with everything it held.
         */
        NOT_RUNNING("not running (disabled, destroyed, or in no level)"),
        /** Its object type is no registered channel, so no query could ask for it; the log says which. */
        UNKNOWN_OBJECT_TYPE("its object type is not a registered channel"),
        /**
         * Nothing on this side can hold a volume: no collision backend for this machine (doc 41 §3.4), or the
         * level's world closed. The body is met as its own box instead.
         */
        NO_BACKEND("no collision backend on this side"),
        /** Its switch is off, leases and all — Set Collision Enabled, a profile, or the editor. */
        SWITCHED_OFF("switched off"),
        /** Its body takes no part in collision: switched off (Set Actor Enable Collision), or a spectator. */
        BODY_OFF("its body takes no part in collision"),
        /**
         * Its bone has no pose this tick: a joint nothing poses, which on a dedicated server is an animation
         * blueprint's every joint under the default {@code ServerPoseEvaluation.NEVER}, and under
         * {@code WHILE_MONTAGE_PLAYING} every joint while no montage plays; or an attack window's shape on a bone the
         * pose does not have. Its reference
         * pose is a matrix, not a place.
         */
        NO_POSE("its bone has no pose this tick"),
        /** Its transform came out not-a-number this tick. */
        NOT_A_NUMBER("its transform came out not-a-number"),
        /** Its body's level stopped tracking it, so it does not tick ({@link ColliderComponent#leaveWorld()}). */
        UNTRACKED("its body is not being ticked (untracked)"),
        /**
         * A mesh collider whose mesh this side has no triangles of: none chosen, or no file of it here; or a convex one
         * whose mesh is not here or is flat.
         */
        NO_MESH("its mesh has no triangles on this side, or no hull");

        private final String why;

        OutOfWorld(String why) {
            this.why = why;
        }

        /** The reason, as the debugger writes it. */
        public String why() {
            return why;
        }
    }

    /**
     * Why the last thing to take this volume out did — written beside every {@code inWorld = false}, one field
     * store on a path that already does more; never written on the way in, which {@link #outOfWorld()} reads
     * off {@link #inWorld} instead.
     */
    private transient OutOfWorld outOfWorld = OutOfWorld.NOT_PLACED;

    /** Why this volume is out of the world, or null when the last placement put it in. */
    @Nullable
    public OutOfWorld outOfWorld() {
        return inWorld ? null : outOfWorld;
    }

    /** Where this volume was last put, measured from {@link #placedOrigin()}. Live and reused. */
    public Vector3f worldPosition() {
        return position;
    }

    /** What {@link #worldPosition()} is measured from: its tree's place in the level as of the last placement. Live. */
    public Vector3dc placedOrigin() {
        return placedOrigin;
    }

    /** Where this volume is in the level, in full precision. */
    public Vec3 worldPositionAbsolute() {
        return new Vec3(placedOrigin.x + position.x, placedOrigin.y + position.y, placedOrigin.z + position.z);
    }

    /** The same, into a caller's vector. */
    public Vector3d worldPositionAbsolute(Vector3d dest) {
        return dest.set(placedOrigin.x + position.x, placedOrigin.y + position.y, placedOrigin.z + position.z);
    }

    /** How it is turned, in level space. Live and reused. */
    public Quaternionf worldRotation() {
        return orientation;
    }

    /** The entity this volume belongs to, or null for a tree riding nothing — an editor preview. */
    @Nullable
    public Entity host() {
        PrefabInstance tree = tree();
        return tree == null ? null : tree.host();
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
        if (surfaceEntry != null) {
            leaveSurfaces(BuildableSurfaces.goneWith(surfaceEntry));
        }
        leaveRoofs();
        // before anything is torn down: whoever was inside has to be told they no longer are
        endAllOverlaps();
        dropPart();
        dropSolid();
        boolean hadVolume = volume != null;
        if (volume != null) {
            volume.close();
            volume = null;
        }
        registeredIn = null;
        registeredWorld = null;
        registeredChannel = 0L;
        registeredMask = 0L;
        registeredScale.zero();
        inWorld = false;
        outOfWorld = OutOfWorld.NOT_RUNNING;
        drawnThisFrame = false;
        drawnWanted = false;
        if (hadVolume) {
            Body.volumesChanged(host());
        }
    }
}
