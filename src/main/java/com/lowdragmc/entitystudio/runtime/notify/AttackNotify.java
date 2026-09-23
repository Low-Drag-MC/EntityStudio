package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.PlacedNotify;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.AttackExclusion;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.BoneAttackSource;
import com.lowdragmc.entitystudio.runtime.combat.ColliderAttackSource;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.combat.HitPayload;
import com.lowdragmc.entitystudio.runtime.combat.LevelSweepQuery;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSelector;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>Attack Window</b> — the notify state that decides whether a swing hits (design doc 32 §3.2):
 * while it is open, its volumes are swept every tick and whatever they meet on the target channel
 * becomes a {@link com.lowdragmc.entitystudio.runtime.combat.Hit}. Unreal ships no such notify —
 * every project writes one on {@code UAnimNotifyState} the same way (doc 32 §1.1) — and this is
 * that one, with the two things those projects converge on built in: hit once per body, sweep
 * between ticks.
 *
 * <p><b>The window does no damage.</b> It produces hits; what a hit does — damage, knockback, a
 * combo counter, a spark — is a listener's business ({@link HitEvents}), and the script that
 * listens reads {@link #payload the payload} the author wrote here to tell a light swing from a
 * heavy one.
 *
 * <p><b>Two kinds of volume</b> ({@link SourceMode}): the {@link ColliderComponent}s on the
 * attacker's prefab whose channel is {@link #sourceChannel} — placed once, visible as gizmos,
 * swapped with the weapon's branch — or a {@link ShapeSource shape of the window's own} on a bone,
 * for a hit box this one stretch of the montage needs and nothing else does.
 *
 * <p><b>Both sides run it; one side counts.</b> The server's hits carry
 * {@code authority = true} and are the only ones anything may deal damage from; a client's own
 * sweep of the same window is for what it may do alone — a spark, a sound, a frame of hit-stop —
 * and its hits say so (doc 32 §3.5). An editor preview has no world to ask and opens no window.
 */
public final class AttackNotify extends ConfiguredStateNotify<AttackWindow>
        implements RelabelableByName, PlacedNotify {

    public static final String ID = "es:attack";
    public static final NotifyType<AttackNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, AttackNotify::new).color(0xFFE0574A).build());

    /**
     * Where the attack volumes come from — see the class note.
     *
     * <p>⚠️ The serialized names are <b>what is written to disk</b>, not decoration: LDLib2 keys an
     * enum's persisted value off {@code getSerializedName()} when the constant is
     * {@code StringRepresentable} ({@code syncdata.accessor.direct.EnumAccessor.getEnumName}), so
     * renaming one of these strings orphans the setting in every saved montage. Those two lowercase
     * words are also what the dropdown row reads, since the configurator's own accessor resolves a label
     * the same way and never looks at the lang file — which is why this row does not read
     * {@code COLLIDERS} the way an enum row without a serialized name does.
     */
    public enum SourceMode implements net.minecraft.util.StringRepresentable {
        /** The colliders on the attacker's prefab whose channel is the source channel. */
        COLLIDERS("colliders"),
        /** The window's own shape, on a bone. */
        SHAPE("shape");

        private final String id;

        SourceMode(String id) {
            this.id = id;
        }

        @Override
        public String getSerializedName() {
            return id;
        }
    }

    /**
     * <b>What swings</b> — the {@code Attack Volume} fold: which of the two sources, and that
     * source's own settings and nothing else.
     *
     * <p>⚠️ The rows are chosen by the mode <b>declaratively</b>: {@code @ConfigSelector}'s
     * sub-builder runs the annotation walk over whichever of {@link #colliders} / {@link #shape} the
     * mode names, so a row for the mode you are not in cannot be on screen and there is no
     * hand-written rebuild to keep in step. (There was one, for exactly one round.)
     */
    public static final class Volume {

        @Configurable(name = "es.notify.attack.source_mode", tips = "es.notify.attack.source_mode.tips")
        @ConfigSelector(subConfiguratorBuilder = "rows")
        public SourceMode mode = SourceMode.COLLIDERS;

        /**
         * ⚠️ {@code @Persisted(subPersisted)} and not {@code @Configurable}: both sources are saved,
         * always — an author who switches to Shape, tunes it, and switches back must find their
         * channel where they left it — but only the chosen one is <b>drawn</b> ({@link #rows}). A
         * {@code @Configurable} here would put the whole of both on screen, under the mode that is
         * supposed to be choosing between them.
         */
        @Persisted(subPersisted = true)
        public final Colliders colliders = new Colliders();

        @Persisted(subPersisted = true)
        public final ShapeSource shape = new ShapeSource();

        /** The rows of whichever source is chosen — see the class note. */
        private void rows(SourceMode chosen, ConfiguratorGroup group) {
            ConfiguratorParser.createConfigurators(group, chosen == SourceMode.SHAPE ? shape : colliders);
        }
    }

    /**
     * {@link SourceMode#COLLIDERS}: which of the prefab's volumes swing.
     *
     * <p>⚠️ {@link #under} answers the second report of this round — <i>"没法指定来自哪一个 collider
     * 会是吗?就全身上下所有的 collider 都可以了?至少也要可以指定哪个 bone 下的 collider 吧"</i> — and it
     * was right: a body with a hurt box on the off hand and a blade in the other swung both.
     */
    public static final class Colliders {

        @Configurable(name = "es.notify.attack.source_channel", tips = "es.notify.attack.source_channel.tips")
        public ChannelName channel = ChannelName.of(CollisionChannels.ATTACK_ID);

        /**
         * The object whose subtree the volumes have to be in — a joint, or any object of the prefab.
         * Empty is the whole prefab.
         *
         * <p>⚠️ A <b>name</b>, not a reference: the window lives on a montage, which is played on
         * whatever prefab has the animation, so the only portable way to point at an object is what
         * it is called — the same reason a {@code BoneName} is a name. Drawn as a bone field because
         * a volume that swings is on a joint in every case worth having; an object that is not a
         * joint still matches by name, the row just says the previewed rig has no such bone.
         */
        @Configurable(name = "es.notify.attack.source_under", tips = "es.notify.attack.source_under.tips")
        public BoneName under = BoneName.EMPTY;
    }

    /**
     * The inline volume of {@link SourceMode#SHAPE}: a collider's four fields without the
     * component, composed the way a collider on that bone would be.
     */
    public static final class ShapeSource {

        @Configurable(name = "es.collider.shape", tips = "es.collider.shape.tips", subConfigurable = true)
        public final EsShape shape = EsShape.box(0.5f, 0.5f, 0.5f);

        @Configurable(name = "es.notify.bone", tips = "es.notify.attack.bone.tips")
        public BoneName bone = BoneName.EMPTY;

        @Configurable(name = "es.collider.offset", tips = "es.collider.offset.tips")
        public Vector3f offset = new Vector3f();

        @Configurable(name = "es.collider.rotation", tips = "es.collider.rotation.tips")
        public Vector3f rotation = new Vector3f();
    }

    /**
     * <b>What it hits and how that is counted</b> — the {@code Targets} fold: the object types it may
     * cut, the three rules of {@code HitLedger}, and who is left out.
     */
    public static final class Rules {

        /**
         * The only object types this swing may cut — empty for everything that answers the swung
         * volume's type (doc 41 §7.3). {@code [es:hurt]} is "authored bodies' parts only": plain
         * Minecraft entities, met as their own box ({@code es:body}), are then left alone.
         */
        @Configurable(name = "es.notify.attack.only_object_types", tips = "es.notify.attack.only_object_types.tips")
        public List<ChannelName> onlyObjectTypes = new ArrayList<>();

        @Configurable(name = "es.notify.attack.sweep", tips = "es.notify.attack.sweep.tips")
        public boolean sweep = true;

        @Configurable(name = "es.notify.attack.rehit_seconds", tips = "es.notify.attack.rehit_seconds.tips")
        @ConfigNumber(range = {0, 60}, wheel = 0.05)
        public float reHitSeconds = 0f;

        @Configurable(name = "es.notify.attack.max_hits", tips = "es.notify.attack.max_hits.tips")
        @ConfigNumber(range = {0, 1000})
        public int maxHits = 0;

        @Configurable(name = "es.notify.attack.hit_self", tips = "es.notify.attack.hit_self.tips")
        public boolean hitSelf = false;

        @Configurable(name = "es.notify.attack.hit_vehicle", tips = "es.notify.attack.hit_vehicle.tips")
        public boolean hitVehicle = false;

        /** Off, so a swing does not cut down the player's own wolf or a teammate — see {@link AttackExclusion}. */
        @Configurable(name = "es.notify.attack.hit_allies", tips = "es.notify.attack.hit_allies.tips")
        public boolean hitAllies = false;

        /** {@link #onlyObjectTypes} as ids. */
        public List<String> onlyObjectTypeIds() {
            List<String> ids = new ArrayList<>(onlyObjectTypes.size());
            for (ChannelName name : onlyObjectTypes) {
                if (!name.id().isEmpty()) {
                    ids.add(name.id());
                }
            }
            return ids;
        }
    }

    /** One row of the payload: a key and its value, edited in place. */
    public static final class PayloadEntry implements HitPayload.Entry {
        private String key;
        private String value;

        public PayloadEntry(String key, String value) {
            this.key = key == null ? "" : key;
            this.value = value == null ? "" : value;
        }

        @Override
        public String key() {
            return key;
        }

        @Override
        public String value() {
            return value;
        }
    }

    @Configurable(name = "es.notify.attack.name", tips = "es.notify.attack.name.tips")
    private String name = "";

    /**
     * <b>The effect this window applies to whatever it hits</b> — doc 33 §4.3.
     *
     * <p>⚠️⚠️ <b>This is the shape Unreal's melee has and ours did not.</b> A hit used to arrive at
     * the character's script as an event, and the graph had to wire up {@code Apply Damage} with a
     * number the author typed twice — once in the payload and once in the node. With an effect named
     * here, the hit <i>is</i> the gameplay effect: the execution reads the attacker's attack power
     * and the victim's armour, the conditional effects come along, the tags are granted, and the
     * graph does not have to be involved at all.
     *
     * <p>⚠️ Resolved in the <b>attacker's</b> library, which it is by construction — the window
     * belongs to the montage on the attacker's own prefab.
     *
     * <p>Empty leaves the hit as it was: an event the graph answers. Both remain, because a hit that
     * does something other than damage is ordinary.
     */
    @Configurable(name = "es.notify.attack.effect", tips = "es.notify.attack.effect.tips")
    @ESAssetRef(ESAssetKinds.EFFECT_ID)
    private AssetRef effect = AssetRef.EMPTY;

    @Configurable(name = "es.notify.attack.volume", tips = "es.notify.attack.volume.tips",
            subConfigurable = true, collapse = false)
    private final Volume volume = new Volume();

    @Configurable(name = "es.notify.attack.targets", tips = "es.notify.attack.targets.tips",
            subConfigurable = true, collapse = false)
    private final Rules rules = new Rules();

    /**
     * Saved and drawn by hand: the persisted walk has no shape for a list of two-string rows, and
     * the Details rows want a {@code +} that adds one.
     */
    private List<PayloadEntry> payload = new ArrayList<>();

    /** The only constructor: {@link NotifyType} makes one and the author fills the rows in. */
    public AttackNotify() {
    }

    public AttackNotify(String name) {
        setName(name);
    }

    // ---- settings

    @Override
    public String name() {
        return name;
    }

    @Override
    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    /** The volume fold, to be edited in place — {@link Volume}. */
    public Volume volume() {
        return volume;
    }

    public SourceMode sourceMode() {
        return volume.mode;
    }

    public void setSourceMode(SourceMode mode) {
        volume.mode = mode == null ? SourceMode.COLLIDERS : mode;
    }

    public String sourceChannel() {
        return volume.colliders.channel.id();
    }

    public void setSourceChannel(String channel) {
        volume.colliders.channel = ChannelName.of(channel);
    }

    /** The object whose subtree the swung volumes must be in; empty is the whole prefab. */
    public String sourceUnder() {
        return volume.colliders.under.name();
    }

    public void setSourceUnder(String objectName) {
        volume.colliders.under = BoneName.of(objectName);
    }

    /** The only object types this swing may cut; empty for any. */
    public List<String> onlyObjectTypes() {
        return rules.onlyObjectTypeIds();
    }

    public void setOnlyObjectTypes(String... objectTypes) {
        rules.onlyObjectTypes = new ArrayList<>();
        for (String type : objectTypes) {
            rules.onlyObjectTypes.add(ChannelName.of(type));
        }
    }

    /** The inline volume, to be edited in place. */
    public ShapeSource shape() {
        return volume.shape;
    }

    /** The counting rules, to be edited in place. */
    public Rules rules() {
        return rules;
    }

    /**
     * What every hit of this window carries: its name, the effect it applies, and the author's rows.
     *
     * <p>⚠️ Its own method so that it can be asserted without a world — the effect reaching the
     * payload is the one link between "the author picked one" and "the hit applies one", and a
     * window that quietly dropped it would land hits that did nothing.
     */
    public HitPayload payloadFor() {
        return HitPayload.of(name, effect.ref(), payload);
    }

    /** The effect every hit of this window applies, or empty. */
    public AssetRef effect() {
        return effect;
    }

    public void setEffect(String ref) {
        this.effect = AssetRef.of(ref);
    }

    /** The payload rows, in the order the author added them. */
    public List<PayloadEntry> payload() {
        return payload;
    }

    /** Adds or replaces one payload value. */
    public void setPayload(String key, String value) {
        for (PayloadEntry entry : payload) {
            if (entry.key.equals(key)) {
                entry.value = value == null ? "" : value;
                return;
            }
        }
        payload.add(new PayloadEntry(key, value));
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String label() {
        return name;
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    @Override
    public boolean relabel(String label) {
        return relabelName(label);
    }

    // ---- persistence: the annotated fields by the walk, the payload rows by hand

    @Override
    public CompoundTag save() {
        CompoundTag tag = super.save();
        if (!payload.isEmpty()) {
            ListTag rows = new ListTag();
            for (PayloadEntry entry : payload) {
                CompoundTag row = new CompoundTag();
                row.putString("key", entry.key);
                row.putString("value", entry.value);
                rows.add(row);
            }
            tag.put("payload", rows);
        }
        return tag;
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        payload = new ArrayList<>();
        if (tag != null && tag.contains("payload", Tag.TAG_LIST)) {
            for (Tag row : tag.getList("payload", Tag.TAG_COMPOUND)) {
                CompoundTag entry = (CompoundTag) row;
                payload.add(new PayloadEntry(entry.getString("key"), entry.getString("value")));
            }
        }
        migrateTargets(tag == null ? null : tag.getCompound("rules"));
    }

    /**
     * A window saved before doc 41 named a target channel and whether plain bodies count; the same
     * answer now is a list of object types — the target's type alone when plain bodies were off, and
     * nothing (whoever answers the attack) when they were on and the target was the usual hurt box.
     */
    private void migrateTargets(@Nullable CompoundTag old) {
        if (old == null || old.contains("onlyObjectTypes")
                || !old.contains("targetChannel") && !old.contains("hitPlainBodies")) {
            return;
        }
        String target = old.contains("targetChannel") ? old.getString("targetChannel") : CollisionChannels.HURT_ID;
        boolean plainBodies = !old.contains("hitPlainBodies") || old.getBoolean("hitPlainBodies");
        if (!plainBodies) {
            setOnlyObjectTypes(target);
        } else if (!CollisionChannels.HURT_ID.equals(CollisionChannels.canonical(target))) {
            setOnlyObjectTypes(target, CollisionChannels.BODY_ID);
        }
    }

    // ---- inspector

    /**
     * Three folds, in the order an author asks the questions: what swings, what it hits and how it
     * counts, what it says. The volume fold is rebuilt when the source mode changes, because
     * {@code Colliders} needs a channel and {@code Shape} needs a shape, a bone and two offsets,
     * and a row for the other mode's settings is a row that does nothing.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // ⚠️ The annotation walk draws the name row, the Attack Volume fold and the Targets fold —
        // including the mode's own sub-rows, which is why there is no hand-written rebuild here any
        // more. The payload is the one thing it has no shape for: a list of two-string rows with a +.
        ConfiguratorParser.createConfigurators(father, this);
        father.addConfigurator(payloadRows());
    }

    private Configurator payloadRows() {
        ArrayConfiguratorGroup<PayloadEntry> rows = new ArrayConfiguratorGroup<>("es.notify.attack.payload",
                false, () -> payload, this::payloadRow, true);
        rows.setTips("es.notify.attack.payload.tips");
        rows.setAddDefault(() -> new PayloadEntry("", ""));
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> payload = new ArrayList<>(list));
        rows.addButton.setId("es_attack_payload_add");
        rows.removeButton.setId("es_attack_payload_remove");
        return rows;
    }

    private Configurator payloadRow(Supplier<PayloadEntry> get, Consumer<PayloadEntry> set) {
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setCanCollapse(false);
        row.addConfigurator(new StringConfigurator("es.notify.attack.payload_key",
                () -> get.get().key, value -> {
            get.get().key = value == null ? "" : value;
            set.accept(get.get());
        }, "", true));
        row.addConfigurator(new StringConfigurator("es.notify.attack.payload_value",
                () -> get.get().value, value -> {
            get.get().value = value == null ? "" : value;
            set.accept(get.get());
        }, "", true));
        return row;
    }

    // ---- placing the shape: what the viewport's gizmo drags ----

    /**
     * <b>The inline shape, as something the editor's gizmo can place.</b>
     *
     * <p>{@link PlacedNotify} is the interface the clip and montage timelines look for when one notify
     * is inspected: the viewport hands that notify the transform gizmo, composed as
     * {@code bone × offset × rotation}. The FX notifies already implement it, so an attack volume gets
     * the same handling by <b>being the same kind of thing</b> rather than by growing an editor of its
     * own — an author drags the damage volume onto the blade instead of typing three numbers and
     * running the game to find out.
     *
     * <p>⚠️ <b>Only meaningful in {@link SourceMode#SHAPE}.</b> In Colliders mode the volumes belong to
     * the prefab's collider components, which have their own gizmos, and moving <i>this</i> offset
     * would move nothing — so the bone and the offsets read as the shape's and writing them is
     * harmless but pointless. The timeline is the one that decides to offer the gizmo at all, and this
     * is what it asks.
     */
    @Override
    public boolean isPlaced() {
        return volume.mode == SourceMode.SHAPE;
    }

    @Override
    public String bone() {
        return volume.shape.bone.name();
    }

    @Override
    public void setBone(String bone) {
        volume.shape.bone = BoneName.of(bone);
    }

    @Override
    public Vector3f locationOffset() {
        return volume.shape.offset;
    }

    @Override
    public Vector3f rotationOffset() {
        return volume.shape.rotation;
    }

    /**
     * <b>The shape's own size, as a scale.</b>
     *
     * <p>⚠️ There is no scale field, and adding one would have been the wrong answer twice over: the
     * volume that is queried is the shape's own numbers, so a second multiplier beside them is a second
     * source of truth, and an author dragging the gizmo's scale handle expects the <b>shape</b> to
     * change — which is what the Inspector's rows would then fail to show.
     *
     * <p>So the scale <i>is</i> the size: a box's half extents, a sphere's radius on all three axes, a
     * capsule's radius across and half height up. Dragging the handle to twice the size doubles exactly
     * the numbers the runtime sweeps, and the rows follow.
     *
     * <p>⚠️ The returned vector is a view this notify owns and refills; writing to it does nothing.
     * {@link #setScale} is the way in, as the interface says.
     */
    @Override
    public Vector3f scale() {
        EsShape shape = volume.shape.shape;
        return switch (shape.kind) {
            case BOX -> scaleView.set(shape.halfExtents);
            case SPHERE -> scaleView.set(shape.radius, shape.radius, shape.radius);
            case CAPSULE -> scaleView.set(shape.radius, shape.halfHeight, shape.radius);
        };
    }

    @Override
    public void setLocationOffset(Vector3f offset) {
        volume.shape.offset.set(offset);
    }

    @Override
    public void setRotationOffset(Vector3f degrees) {
        volume.shape.rotation.set(degrees);
    }

    /**
     * ⚠️ <b>Clamped to the same range the rows are drawn with</b> ({@link EsShape#MIN_RADIUS}). A gizmo
     * is the one writer of these numbers that does not go through the configurator declaring their
     * range, and dragging a scale handle to the volume's centre wrote a radius of 0 — a swept volume
     * that is a point, with an Inspector row displaying a number its own range forbids.
     */
    @Override
    public void setScale(Vector3f scale) {
        EsShape shape = volume.shape.shape;
        switch (shape.kind) {
            case BOX -> shape.halfExtents.set(EsShape.clampRadius(Math.abs(scale.x)),
                    EsShape.clampRadius(Math.abs(scale.y)), EsShape.clampRadius(Math.abs(scale.z)));
            // ⚠️ The average of the three, not one axis: a sphere has one number and the gizmo has
            // three handles, so dragging any of them has to grow it. Taking x alone would make two of
            // the three handles look broken.
            case SPHERE -> shape.radius = EsShape.clampRadius(
                    (Math.abs(scale.x) + Math.abs(scale.y) + Math.abs(scale.z)) / 3f);
            case CAPSULE -> {
                shape.radius = EsShape.clampRadius((Math.abs(scale.x) + Math.abs(scale.z)) / 2f);
                shape.halfHeight = EsShape.clampHalfHeight(Math.abs(scale.y));
            }
        }
    }

    /** See {@link #scale()}: refilled per read, never handed out as a field. */
    private final Vector3f scaleView = new Vector3f();

    // ---- the window

    @Override
    @Nullable
    public AttackWindow begin(NotifyContext ctx) {
        // ⚠️ A window that hits is still a window: the montage's listeners and a Play Montage node's
        // On Notify Begin / End pins hear it under its Name, exactly as a Montage Notify Window is
        // heard. Without this an author who wanted "the blade is live" as well as the hits would have
        // to place two notifies over the same moment and keep their names in step.
        MontageNotify.broadcast(ctx, name, true);
        ESObject owner = ctx.host() instanceof ESObject object ? object : null;
        PrefabInstance tree = owner == null ? null : owner.tree();
        Entity host = tree == null ? null : tree.host();
        if (host == null) {
            return null;   // a preview: no world to ask. The editor draws the volume itself.
        }
        List<AttackWindow.Source> sources = sources(ctx, tree, host);
        if (sources.isEmpty()) {
            return null;
        }
        Level level = host.level();
        AttackWindow.Query query = new LevelSweepQuery(level, sourceChannel(), onlyObjectTypes(),
                new AttackExclusion(host, rules.hitSelf, rules.hitVehicle, rules.hitAllies));
        AttackWindow.Context context = new AttackWindow.Context(host, tree, payloadFor(),
                name, ctx.instanceId(), ctx.montageInstanceId(), !level.isClientSide());
        AttackWindow window = new AttackWindow(sources, query, HitEvents.sinkFor(tree), context,
                rules.sweep, rules.reHitSeconds, rules.maxHits);
        window.begin();
        // so that F3+B can draw what is being swung — see OpenAttackWindows on why this is here and
        // not inside the window
        OpenAttackWindows.opened(window);
        return window;
    }

    @Override
    public void tick(NotifyContext ctx, @Nullable AttackWindow window) {
        if (window != null) {
            window.tick(Math.max(0f, ctx.frameDelta()));
        }
    }

    @Override
    public void end(NotifyContext ctx, @Nullable AttackWindow window) {
        // the blades it borrowed go back (doc 41 §4.3); a hit already delivered is a hit. The broadcast
        // is the other half of begin's — see there.
        if (window != null) {
            window.close();
            OpenAttackWindows.closed(window);
        }
        MontageNotify.broadcast(ctx, name, false);
    }

    /** The volumes this window swings on {@code tree} — see {@link SourceMode}. */
    private List<AttackWindow.Source> sources(NotifyContext ctx, PrefabInstance tree, Entity host) {
        List<AttackWindow.Source> sources = new ArrayList<>(2);
        ShapeSource shape = volume.shape;
        if (volume.mode == SourceMode.SHAPE) {
            sources.add(new BoneAttackSource(ctx.bones(), tree, host, shape.bone.name(), shape.shape,
                    shape.offset, shape.rotation, name));
            return sources;
        }
        String channel = CollisionChannels.canonical(sourceChannel());
        String under = sourceUnder();
        // ⚠️ The search starts at the named object when there is one, so a blade in one hand and a
        // shield volume in the other are not the same swing. Empty is the whole prefab, which is what
        // a body with one weapon wants and what this used to be unconditionally.
        ESObject from = under.isEmpty() ? tree.root() : tree.root().findByName(under);
        if (from == null) {
            WarnOnce.warn("attack-no-object-" + tree.prefabRef() + "-" + under,
                    "attack window '{}' swings the volumes under '{}', and this prefab ({}) has no "
                            + "object of that name — nothing will be swung", name, under, tree.prefabRef());
            return sources;
        }
        for (ColliderComponent collider : from.getComponentsInChildren(ColliderComponent.class,
                new ArrayList<>(4))) {
            if (collider.isActive() && channel.equals(collider.objectType())) {
                sources.add(new ColliderAttackSource(collider, name));
            }
        }
        if (sources.isEmpty()) {
            // said once per prefab and window, not per swing: a window with nothing to swing looks
            // exactly like a window that does not work, and this is the only thing that can say why
            WarnOnce.warn("attack-no-collider-" + tree.prefabRef() + "-" + name,
                    "attack window '{}' on {} found no active collider on channel '{}'{} to swing; "
                            + "give the weapon a Collider on that channel, or switch the window to "
                            + "its own Shape", name, tree.prefabRef(), channel,
                    under.isEmpty() ? "" : " under '" + under + "'");
        }
        return sources;
    }
}
