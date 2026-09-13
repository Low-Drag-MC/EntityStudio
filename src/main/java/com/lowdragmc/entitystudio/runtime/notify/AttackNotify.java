package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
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
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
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
public final class AttackNotify extends ConfiguredStateNotify<AttackWindow> implements RelabelableByName {

    public static final String ID = "es:attack";
    public static final NotifyType<AttackNotify> TYPE = NotifyTypes.register(
            NotifyType.builder(ID, NotifyKind.STATE, AttackNotify::new).color(0xFFE0574A).build());

    /** Where the attack volumes come from — see the class note. */
    public enum SourceMode {
        /** The colliders on the attacker's prefab whose channel is the source channel. */
        COLLIDERS,
        /** The window's own shape, on a bone. */
        SHAPE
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

    /** How the window counts what it meets — the three rules of {@code HitLedger}, plus who is left out. */
    public static final class Rules {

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

        /**
         * <b>On</b>, and the default matters: almost everything a character fights in Minecraft — a
         * zombie, a cow, another player — carries no volume of ours, and a window that could only
         * hit our own bodies would look broken the first time anybody tried it. See
         * {@link com.lowdragmc.entitystudio.runtime.combat.PlainBodies}.
         */
        @Configurable(name = "es.notify.attack.hit_plain_bodies", tips = "es.notify.attack.hit_plain_bodies.tips")
        public boolean hitPlainBodies = true;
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

    @Configurable(name = "es.notify.attack.source_mode", tips = "es.notify.attack.source_mode.tips")
    private SourceMode sourceMode = SourceMode.COLLIDERS;

    @Configurable(name = "es.notify.attack.source_channel", tips = "es.notify.attack.source_channel.tips")
    private String sourceChannel = CollisionChannels.ATTACK_ID;

    @Configurable(name = "es.notify.attack.shape", subConfigurable = true)
    private final ShapeSource shape = new ShapeSource();

    @Configurable(name = "es.notify.attack.target_channel", tips = "es.notify.attack.target_channel.tips")
    private String targetChannel = CollisionChannels.HURT_ID;

    @Configurable(name = "es.notify.attack.rules", subConfigurable = true)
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

    public SourceMode sourceMode() {
        return sourceMode;
    }

    public void setSourceMode(SourceMode mode) {
        this.sourceMode = mode == null ? SourceMode.COLLIDERS : mode;
    }

    public String sourceChannel() {
        return sourceChannel;
    }

    public void setSourceChannel(String channel) {
        this.sourceChannel = channel == null ? "" : channel;
    }

    public String targetChannel() {
        return targetChannel;
    }

    public void setTargetChannel(String channel) {
        this.targetChannel = channel == null ? "" : channel;
    }

    /** The inline volume, to be edited in place. */
    public ShapeSource shape() {
        return shape;
    }

    /** The counting rules, to be edited in place. */
    public Rules rules() {
        return rules;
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
        father.addConfigurator(new StringConfigurator("es.notify.attack.name", () -> name, this::setName, "", true)
                .setTips("es.notify.attack.name.tips"));
        father.addConfigurator(volumeRows());
        father.addConfigurator(targetRows());
        father.addConfigurator(payloadRows());
    }

    private Configurator volumeRows() {
        return new ConfiguratorGroup("es.notify.attack.volume", false) {
            private SourceMode builtFor;

            {
                setTips("es.notify.attack.volume.tips");
                rebuild();
            }

            private void rebuild() {
                removeAllConfigurators();
                builtFor = sourceMode;
                addConfigurator(new SelectorConfigurator<>("es.notify.attack.source_mode",
                        () -> sourceMode, AttackNotify.this::setSourceMode, SourceMode.COLLIDERS, true,
                        List.of(SourceMode.values()),
                        mode -> Component.translatable("es.notify.attack.source_mode."
                                + mode.name().toLowerCase(Locale.ROOT)).getString())
                        .setTips("es.notify.attack.source_mode.tips"));
                addConfigurator(channelRow("es.notify.attack.source_channel", () -> sourceChannel,
                        AttackNotify.this::setSourceChannel, CollisionChannels.ATTACK_ID)
                        .setTips("es.notify.attack.source_channel.tips"));
                if (sourceMode == SourceMode.SHAPE) {
                    ConfiguratorParser.createConfigurators(this, shape);
                }
            }

            @Override
            public void screenTick() {
                super.screenTick();
                if (sourceMode != builtFor) {
                    rebuild();
                }
            }
        };
    }

    private Configurator targetRows() {
        ConfiguratorGroup group = new ConfiguratorGroup("es.notify.attack.targets", false);
        group.setTips("es.notify.attack.targets.tips");
        group.addConfigurator(channelRow("es.notify.attack.target_channel", () -> targetChannel,
                this::setTargetChannel, CollisionChannels.HURT_ID)
                .setTips("es.notify.attack.target_channel.tips"));
        ConfiguratorParser.createConfigurators(group, rules);
        return group;
    }

    /**
     * A channel is picked from the <b>registered</b> ids, not typed: a channel nothing registered is
     * a window that silently never hits, the same reason a collider's response rows are a dropdown.
     */
    private static Configurator channelRow(String key, Supplier<String> get, Consumer<String> set, String fallback) {
        List<String> ids = CollisionChannels.ids();
        return new SelectorConfigurator<>(key,
                () -> ids.contains(get.get()) ? get.get() : fallback,
                set, fallback, true, ids, id -> id);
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
        AttackWindow.Query query = new LevelSweepQuery(level, host, sourceChannel, targetChannel,
                new AttackExclusion(host, rules.hitSelf, rules.hitVehicle, rules.hitAllies),
                rules.hitPlainBodies);
        AttackWindow.Context context = new AttackWindow.Context(host, tree, HitPayload.of(name, payload),
                name, ctx.instanceId(), ctx.montageInstanceId(), !level.isClientSide());
        AttackWindow window = new AttackWindow(sources, query, HitEvents.sinkFor(tree), context,
                rules.sweep, rules.reHitSeconds, rules.maxHits);
        window.begin();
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
        // nothing to close about the hitting: the window's state is dropped with it, and a hit
        // already delivered is a hit. The broadcast is the other half of begin's — see there.
        MontageNotify.broadcast(ctx, name, false);
    }

    /** The volumes this window swings on {@code tree} — see {@link SourceMode}. */
    private List<AttackWindow.Source> sources(NotifyContext ctx, PrefabInstance tree, Entity host) {
        List<AttackWindow.Source> sources = new ArrayList<>(2);
        if (sourceMode == SourceMode.SHAPE) {
            sources.add(new BoneAttackSource(ctx.bones(), tree, host, shape.bone.name(), shape.shape,
                    shape.offset, shape.rotation, name));
            return sources;
        }
        List<ColliderComponent> colliders = tree.root().getComponentsInChildren(ColliderComponent.class,
                new ArrayList<>(4));
        for (ColliderComponent collider : colliders) {
            if (collider.isActive() && sourceChannel.equals(collider.channel())) {
                sources.add(new ColliderAttackSource(collider, name));
            }
        }
        if (sources.isEmpty()) {
            // said once per prefab and window, not per swing: a window with nothing to swing looks
            // exactly like a window that does not work, and this is the only thing that can say why
            WarnOnce.warn("attack-no-collider-" + tree.prefabRef() + "-" + name,
                    "attack window '{}' on {} found no active collider on channel '{}' to swing; "
                            + "give the weapon a Collider on that channel, or switch the window to "
                            + "its own Shape", name, tree.prefabRef(), sourceChannel);
        }
        return sources;
    }
}
