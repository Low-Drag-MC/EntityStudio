package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.notify.PlacedNotify;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackReports;
import com.lowdragmc.entitystudio.runtime.combat.AttackRules;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.Attacks;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSelector;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Attack Window</b> — the notify state that decides whether a swing hits (design doc 32 §3.2, doc 41
 * §7): while it is open, its volumes are swept every tick and whatever they meet becomes a
 * {@link com.lowdragmc.entitystudio.runtime.combat.Hit}. Unreal ships no such notify — every project
 * writes one on {@code UAnimNotifyState} the same way (doc 32 §1.1) — and this is that one, with the
 * things those projects converge on built in: hit once per body, sweep between ticks, a wall stops it.
 *
 * <p>It is put together by {@link Attacks}, the same builder a script's {@code Attack Sweep} and Java
 * use, so the three are one pipeline.
 *
 * <p><b>Two kinds of volume</b> ({@link SourceMode}): the {@code Volumes} of the attacker's prefab of the
 * attack type — placed once, visible as gizmos, swapped with the weapon's branch — or a
 * {@link ShapeSource Shape} of the window's own on a bone, which goes into the world as a volume for as
 * long as the window is open (doc 41 §7.2).
 *
 * <p><b>What a hit does</b> is on the window as its {@link AttackActions}: the effects applied to what it
 * hit, the Set By Caller numbers they read, the tags that say what this blow is, and the events it
 * sends. A hit with none of those is heard by its listeners and nothing more.
 *
 * <p><b>Both sides run it; one side counts.</b> The server's hits carry {@code authority = true} and
 * only they run the actions; a client's own sweep of the same window is for what it may do alone — a
 * spark, a sound, a frame of hit-stop (doc 32 §3.5). An editor preview has no world to ask and opens no
 * window.
 *
 * <p>⭐ <b>Except what the steering player sees land</b> (doc 32 §10): on a body a player steers, a window on a
 * montage that player's client plays too — predicted, or mirrored from a server-initiated run — sends the client's
 * hits up while the body is posed ({@link AttackReports}), and the server lands
 * each one it can bear out beside its own sweep's — the server's copy of the blade runs ahead of the body the
 * client's moves carry, and missed blows the player watched land. {@link AttackRules#produceHitsOnServer} turns it
 * off for a window.
 */
public final class AttackNotify extends ConfiguredStateNotify<AttackWindow> implements RelabelableByName, PlacedNotify {

    public static final String ID = "es:attack";
    public static final NotifyType<AttackNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, AttackNotify::new)
                    .color(0xFFE0574A)
                    .build());

    /**
     * Where the attack volumes come from — see the class note.
     *
     * <p>⚠️ The serialized names are <b>what is written to disk</b>, not decoration: LDLib2 keys an
     * enum's persisted value off {@code getSerializedName()} when the constant is
     * {@code StringRepresentable} ({@code syncdata.accessor.direct.EnumAccessor.getEnumName}), and reads
     * a name it does not know back as <b>null</b>. {@code volumes} was {@code colliders} until doc 41
     * renamed it, which {@link #load} maps back. Those lowercase words are also what the dropdown row
     * reads — the configurator's accessor resolves a label the same way and never looks at the lang file.
     */
    public enum SourceMode implements StringRepresentable {
        /** The volumes on the attacker's prefab of the attack type. */
        VOLUMES("volumes"),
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
     * <b>What swings</b> — the {@code Attack Volume} fold: which of the two sources, and that source's
     * own settings and nothing else.
     *
     * <p>⚠️ The rows are chosen by the mode <b>declaratively</b>: {@code @ConfigSelector}'s sub-builder
     * runs the annotation walk over whichever of {@link #colliders} / {@link #shape} the mode names, so
     * a row for the mode you are not in cannot be on screen and there is no hand-written rebuild to keep
     * in step. (There was one, for exactly one round.)
     */
    public static final class Volume {

        @Configurable(name = "es.notify.attack.source_mode", tips = "es.notify.attack.source_mode.tips")
        @ConfigSelector(subConfiguratorBuilder = "rows")
        public SourceMode mode = SourceMode.VOLUMES;

        /**
         * ⚠️ {@code @Persisted(subPersisted)} and not {@code @Configurable}: both sources are saved,
         * always — an author who switches to Shape, tunes it, and switches back must find their type
         * where they left it — but only the chosen one is <b>drawn</b> ({@link #rows}).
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
     * {@link SourceMode#VOLUMES}: which of the prefab's volumes swing.
     *
     * <p>⚠️ {@link #under} answers the second report of this round — <i>"没法指定来自哪一个 collider
     * 会是吗?就全身上下所有的 collider 都可以了?至少也要可以指定哪个 bone 下的 collider 吧"</i> — and it
     * was right: a body with a hurt box on the off hand and a blade in the other swung both.
     */
    public static final class Colliders {

        /** The object type of the volumes that swing — and what the swing asks as. */
        @Configurable(name = "es.notify.attack.source_channel", tips = "es.notify.attack.source_channel.tips")
        public ChannelName channel = ChannelName.of(CollisionChannels.ATTACK_ID);

        /**
         * The object whose subtree the volumes have to be in — a joint, or any object of the prefab.
         * Empty is the whole prefab.
         *
         * <p>⚠️ A <b>name</b>, not a reference: the window lives on a montage, which is played on
         * whatever prefab has the animation, so the only portable way to point at an object is what it
         * is called — the same reason a {@code BoneName} is a name.
         */
        @Configurable(name = "es.notify.attack.source_under", tips = "es.notify.attack.source_under.tips")
        public BoneName under = BoneName.EMPTY;
    }

    /**
     * The inline volume of {@link SourceMode#SHAPE}: a collider's fields without an object to carry it,
     * composed the way a collider on that bone would be — and in the world as one while the window is
     * open (doc 41 §7.2).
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

        /**
         * <b>What the shape is</b> — its collision preset, which is also what the swing asks as. A blade
         * by default: dark until the window lights it, and seen by a shield's overlaps while it is lit.
         *
         * <p>⚠️ It used to ask as the Volumes mode's type, a row this mode does not even show.
         */
        @Configurable(name = "es.notify.attack.shape_profile", tips = "es.notify.attack.shape_profile.tips")
        public ProfileName profile = ProfileName.of(CollisionProfiles.ATTACK_VOLUME);
    }

    @Configurable(name = "es.notify.attack.name", tips = "es.notify.attack.name.tips")
    private String name = "";

    @Configurable(
            name = "es.notify.attack.volume",
            tips = "es.notify.attack.volume.tips",
            subConfigurable = true,
            collapse = false)
    private final Volume volume = new Volume();

    @Configurable(
            name = "es.notify.attack.targets",
            tips = "es.notify.attack.targets.tips",
            subConfigurable = true,
            collapse = false)
    private final AttackRules rules = new AttackRules();

    /** Drawn as a fold of its own and saved by hand — {@link AttackActions} carries its own codec. */
    private AttackActions actions = new AttackActions();

    /** The only constructor: {@link NotifyType} makes one and the author fills the rows in. */
    public AttackNotify() {}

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
        volume.mode = mode == null ? SourceMode.VOLUMES : mode;
    }

    /** The object type of the volumes that swing, in Volumes mode. */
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
        rules.onlyObjectTypes(objectTypes);
    }

    /** The inline volume, to be edited in place. */
    public ShapeSource shape() {
        return volume.shape;
    }

    /** What the window may hit and how it counts, to be edited in place. */
    public AttackRules rules() {
        return rules;
    }

    /** What a hit of this window does, to be edited in place. */
    public AttackActions actions() {
        return actions;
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

    // ---- persistence: the annotated fields by the walk, the actions by their own codec

    @Override
    public CompoundTag save() {
        CompoundTag tag = super.save();
        CompoundTag saved = actions.save();
        if (!saved.isEmpty()) {
            tag.put("actions", saved);
        }
        return tag;
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        if (volume.mode == null) {
            volume.mode = SourceMode.VOLUMES; // "colliders", before doc 41 named it
        }
        actions = new AttackActions();
        if (tag == null) {
            return;
        }
        if (tag.contains("actions", Tag.TAG_COMPOUND)) {
            actions.load(tag.getCompound("actions"));
        } else {
            migratePayload(tag);
        }
        migrateTargets(tag.getCompound("rules"));
    }

    /**
     * A window saved before doc 41 carried one effect and a payload of string rows. The effect is the
     * first of the effects now; every row whose value is a number is a Set By Caller under a tag of the
     * row's own name — which is what the effect's executions were reading it as — and a row that is not
     * a number had only ever been read by a graph, which reads Set By Caller now, so it is dropped.
     */
    private void migratePayload(CompoundTag tag) {
        String effect = tag.getString("effect");
        if (!effect.isEmpty()) {
            actions.effect(effect);
        }
        for (Tag row : tag.getList("payload", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) row;
            GameplayTag key = GameplayTag.tryOf(entry.getString("key"));
            if (key == null || key.isNone()) {
                continue;
            }
            try {
                actions.setByCaller(
                        key, Float.parseFloat(entry.getString("value").trim()));
            } catch (NumberFormatException ignored) {
                // not a number: nothing but a graph ever read it
            }
        }
    }

    /**
     * A window saved before doc 41 named a target channel and whether plain bodies count; the same
     * answer now is a list of object types — the target's type alone when plain bodies were off, and
     * nothing (whoever answers the attack) when they were on and the target was the usual hurt box.
     */
    private void migrateTargets(@Nullable CompoundTag old) {
        if (old == null
                || old.contains("onlyObjectTypes")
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
     * Four folds, in the order an author asks the questions: what swings, what it hits and how it
     * counts, and what a hit does.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        // the annotation walk draws the name row, the Attack Volume fold and the Targets fold — including
        // the mode's own sub-rows; the actions draw themselves, rows by hand included
        ConfiguratorParser.createConfigurators(father, this);
        ConfiguratorGroup group = new ConfiguratorGroup("es.notify.attack.actions", false);
        group.setTips("es.notify.attack.actions.tips");
        actions.buildConfigurator(group);
        father.addConfigurator(group);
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
     * <p>⚠️ <b>Only meaningful in {@link SourceMode#SHAPE}.</b> In Volumes mode the volumes belong to the
     * prefab's collider components, which have their own gizmos, and moving <i>this</i> offset would move
     * nothing — so the timeline asks this before it offers the gizmo at all.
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
     * capsule's radius across and half height up.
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
     * ⚠️ <b>Clamped to the same range the rows are drawn with</b> ({@link EsShape#MIN_RADIUS}). A gizmo is
     * the one writer of these numbers that does not go through the configurator declaring their range,
     * and dragging a scale handle to the volume's centre wrote a radius of 0.
     */
    @Override
    public void setScale(Vector3f scale) {
        EsShape shape = volume.shape.shape;
        switch (shape.kind) {
            case BOX ->
                shape.halfExtents.set(
                        EsShape.clampRadius(Math.abs(scale.x)),
                        EsShape.clampRadius(Math.abs(scale.y)),
                        EsShape.clampRadius(Math.abs(scale.z)));
            // ⚠️ The average of the three, not one axis: a sphere has one number and the gizmo has three
            // handles, so dragging any of them has to grow it
            case SPHERE ->
                shape.radius = EsShape.clampRadius((Math.abs(scale.x) + Math.abs(scale.y) + Math.abs(scale.z)) / 3f);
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
            return null; // a preview: no world to ask. The editor draws the volume itself.
        }
        Attacks.Attack attack = Attacks.by(tree)
                .named(name)
                .activation(ctx.instanceId(), ctx.montageInstanceId())
                .rules(rules)
                .actions(actions);
        ShapeSource shape = volume.shape;
        if (volume.mode == SourceMode.SHAPE) {
            attack.shape(ctx.bones(), shape.bone.name(), shape.shape, shape.offset, shape.rotation, shape.profile.id());
        } else {
            attack.volumes(sourceChannel(), sourceUnder());
        }
        // ⭐ a body a player steers, on a montage that player predicted: what the player sees land, lands (doc 32 §10)
        AttackReports reports = reported(ctx, tree, host);
        AttackReports.Outbox outbox = null;
        if (reports != null) {
            if (host.level().isClientSide()) {
                outbox = reports.outbox(
                        ctx.montageInstanceId(), ctx.sourceName(), ctx.event().id());
                attack.forwardTo(outbox);
            } else {
                attack.takeReports();
            }
        }
        AttackWindow window = attack.open();
        if (window != null) {
            // so that F3+B can draw what is being swung — see OpenAttackWindows on why this is here and
            // not inside the window
            OpenAttackWindows.opened(window);
            if (outbox != null) {
                outbox.flush(); // what the opening overlap met
            } else if (window.takesReports()) {
                reports.opened(
                        ctx.montageInstanceId(), ctx.sourceName(), ctx.event().id(), window, rules.reportTolerance);
            }
        }
        return window;
    }

    /**
     * <b>Whether this window's hits are reported</b> by the client that steers the body (doc 32 §10), and the
     * component's reports if they are — null otherwise. Both sides answer it alike, from what both can see:
     * <ul>
     *   <li>not {@link AttackRules#produceHitsOnServer};</li>
     *   <li>on a montage <b>both copies play under one key</b> — one the steering client predicted, or a
     *       server-initiated run it mirrors (Unreal's ServerInitiated, whose client sends target data under the
     *       server's key: {@code AbilitySystemComponent_Abilities.cpp:1895-1904, 2443-2447}). A play only the server
     *       runs is the server's to decide, as a ServerOnly ability has no client run; a clip's window has no play to
     *       name at all;</li>
     *   <li>on a body a player steers, through a mount with {@code CONTROL} — the reports travel by a server call,
     *       which only such a mount may make;</li>
     *   <li>and this is the steering client, or the server: a watcher's copy reports nothing.</li>
     * </ul>
     */
    @Nullable
    private AttackReports reported(NotifyContext ctx, PrefabInstance tree, Entity host) {
        if (rules.produceHitsOnServer
                || ctx.montageInstanceId() == 0
                || !tree.controlsHost()
                || ESEntityRuntime.controllingPlayer(host) == null) {
            return null;
        }
        boolean steeringHere = ESEntityRuntime.isLocallyControlled(host);
        if (host.level().isClientSide() != steeringHere) {
            return null; // a watcher, or a server whose own AI steers it
        }
        AttackReports reports = ctx.env().service(AttackReports.class);
        return reports != null && reports.playOf(ctx.montageInstanceId()) != null ? reports : null;
    }

    @Override
    public void tick(NotifyContext ctx, @Nullable AttackWindow window) {
        if (window != null) {
            window.tick(Math.max(0f, ctx.frameDelta()));
            if (window.forward() instanceof AttackReports.Outbox outbox) {
                outbox.flush();
            }
        }
    }

    @Override
    public void end(NotifyContext ctx, @Nullable AttackWindow window) {
        // the blades it borrowed go back (doc 41 §4.3), its own shape leaves the world; a hit already
        // delivered is a hit. The broadcast is the other half of begin's — see there.
        if (window != null) {
            window.close();
            OpenAttackWindows.closed(window);
            if (window.forward() instanceof AttackReports.Outbox outbox) {
                outbox.flush();
            }
            AttackReports reports = window.takesReports() ? ctx.env().service(AttackReports.class) : null;
            if (reports != null) {
                reports.closed(window); // and goes on taking the reports that come after it for a while
            }
        }
        MontageNotify.broadcast(ctx, name, false);
    }
}
