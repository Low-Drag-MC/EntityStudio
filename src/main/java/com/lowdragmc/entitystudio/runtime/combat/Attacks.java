package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PoseBoneLocator;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Starting an attack from Java — the pipeline an Attack Window runs, for whoever wants it without a notify (doc 41
 * §7.6): an explosion's area, a thrust between two points, a projectile's step, a window a charging body keeps open
 * itself. The window and the {@code Attack Sweep} / {@code Attack Overlap} nodes are all made here, so there is one way
 * an attack is put together.
 *
 * <pre>
 * List&lt;Hit&gt; hits = Attacks.by(tree)
 *         .volumes(CollisionChannels.ATTACK_ID, "Hand_R")        // what swings
 *         .rules(new AttackRules().onlyObjectTypes(HURT_ID))     // what it may hit, and how often
 *         .actions(new AttackActions().effect("es:slash").setByCaller(DAMAGE, 7f))
 *         .named("Slash")
 *         .sweep(from, to);                                      // or .overlap(), or .open()
 * </pre>
 *
 * <p>Every hit goes through {@link HitEvents}: both sides are told, then the bus, then the actions.
 */
public final class Attacks {

    private Attacks() {}

    /** An attack by the entity {@code tree} rides, swinging that tree's volumes. */
    public static Attack by(PrefabInstance tree) {
        return new Attack(tree.host(), tree);
    }

    /** An attack by {@code attacker}, swinging the volumes of every prefab it wears. */
    public static Attack by(Entity attacker) {
        return new Attack(attacker, null);
    }

    /** One attack being put together — see the class note. */
    public static final class Attack {

        @Nullable
        private final Entity attacker;

        @Nullable
        private final PrefabInstance tree;

        private final List<AttackWindow.Source> sources = new ArrayList<>(2);
        private final List<ColliderComponent> carried = new ArrayList<>(0);
        private String channel = "";
        private AttackRules rules = new AttackRules();
        private AttackActions actions = new AttackActions();
        private String name = "";
        private int windowId;
        private int montageInstanceId;

        @Nullable
        private Boolean authority;

        private AttackWindow.Sink sink = HitEvents::dispatch;
        private boolean takeReports;

        @Nullable
        private AttackWindow.Forward forward;

        private Attack(@Nullable Entity attacker, @Nullable PrefabInstance tree) {
            this.attacker = attacker;
            this.tree = tree;
        }

        // ---- what swings ----

        /**
         * Volumes (doc 41 §7.2): the volumes of type {@code objectType} on the attacking prefab, at or below the
         * object named {@code under} — the hand that holds the blade — or anywhere when {@code under} is empty.
         */
        public Attack volumes(String objectType, String under) {
            String type = volumeType(objectType);
            int before = sources.size();
            for (PrefabInstance each : trees()) {
                addVolumes(ColliderComponent.find(each, under, List.of(type)));
            }
            return saidIfNone(before, type, under);
        }

        /**
         * {@link #volumes}, and the same in every other prefab the entity wears — a weapon mounted beside the body,
         * which a montage on the body swings: {@code under} looked for by name in each, and whatever of theirs hangs on
         * {@code under} here counted as below it ({@link ColliderComponent#findWorn}).
         */
        public Attack wornVolumes(String objectType, String under) {
            String type = volumeType(objectType);
            int before = sources.size();
            if (tree == null) {
                // an attack by the entity already swings every prefab it wears
                return volumes(objectType, under);
            }
            addVolumes(ColliderComponent.findWorn(tree, under, List.of(type)));
            return saidIfNone(before, type, under);
        }

        /**
         * The volumes of the prefab the entity wears under the mount {@code mountId} — {@code "mainhand"},
         * {@code "offhand"}: two copies of one weapon on two mounts, told apart by where they are worn.
         */
        public Attack volumesOn(String mountId, String objectType, String under) {
            String type = volumeType(objectType);
            int before = sources.size();
            ESEntityRuntime runtime = tree != null || attacker == null ? null : ESEntityRuntime.of(attacker);
            PrefabInstance worn =
                    tree != null ? tree.beside(mountId) : runtime == null ? null : runtime.instance(mountId);
            if (worn != null) {
                addVolumes(ColliderComponent.find(worn, under, List.of(type)));
            }
            return saidIfNone(before, type, under);
        }

        private String volumeType(@Nullable String objectType) {
            String type = CollisionChannels.canonical(
                    objectType == null || objectType.isEmpty() ? CollisionChannels.ATTACK_ID : objectType);
            channel = type;
            return type;
        }

        private void addVolumes(List<ColliderComponent> found) {
            for (ColliderComponent collider : found) {
                sources.add(new ColliderAttackSource(collider, name));
            }
        }

        private Attack saidIfNone(int before, String type, @Nullable String under) {
            if (sources.size() == before) {
                // said once per attacker and attack, not per swing: an attack with nothing to swing looks exactly like
                // one that does not work, and this is the only thing that can say why
                WarnOnce.warn(
                        "attack-no-collider-" + describe() + "-" + name + "-" + under,
                        "attack '{}' on {} found no active volume of type '{}'{} to swing; give the "
                                + "weapon a Collider of that type, or give the attack a Shape of its own",
                        name,
                        describe(),
                        type,
                        under == null || under.isEmpty() ? "" : " under '" + under + "'");
            }
            return this;
        }

        /** One particular volume — a script's wired collider. */
        public Attack volume(ColliderComponent volume) {
            if (volume != null) {
                channel = volume.objectType();
                sources.add(new ColliderAttackSource(volume, name));
            }
            return this;
        }

        /**
         * A source of Java's own (doc 41 §14) — anything that can say each tick what shape it is and where: a
         * projectile's head, a beam's tip, the links of a chain. Swept and overlapped as a volume is, and asking as
         * {@code es:attack} unless a volume above said otherwise.
         */
        public Attack source(AttackWindow.Source source) {
            if (source != null) {
                sources.add(source);
            }
            return this;
        }

        /**
         * Shape (doc 41 §7.2): a volume of the attack's own, hung on {@code bone} of the pose {@code bones} reads, with
         * {@code profile}'s collision — made for this attack and taken out of the world when it ends. In the world
         * meanwhile exactly as a volume of the prefab would be.
         */
        public Attack shape(
                BoneLocator bones, String bone, EsShape shape, Vector3f offset, Vector3f rotation, String profile) {
            if (tree == null) {
                throw new IllegalStateException(
                        "a Shape hangs on a prefab's pose: start the attack with Attacks.by(tree)");
            }
            BonePlacement placement = new BonePlacement(bones, tree, bone, name);
            ColliderComponent volume = ColliderComponent.carried(tree, profile, shape, offset, rotation, placement);
            channel = volume.objectType();
            carried.add(volume);
            // the pose the bone is of, when it is one — so the sweep can follow it (AttackRules.followPose)
            sources.add(new ColliderAttackSource(
                    volume,
                    name,
                    placement.bone(),
                    bones instanceof PoseBoneLocator located ? located.source() : null));
            return this;
        }

        // ---- the rest ----

        public Attack rules(AttackRules rules) {
            this.rules = rules == null ? new AttackRules() : rules;
            return this;
        }

        public Attack actions(AttackActions actions) {
            this.actions = actions == null ? new AttackActions() : actions;
            return this;
        }

        /** What the hits are called — {@code On Hit} filters on it. Name the attack before its sources. */
        public Attack named(String name) {
            this.name = name == null ? "" : name;
            return this;
        }

        /** Which activation: a notify's instance and the montage play it is on. */
        public Attack activation(int windowId, int montageInstanceId) {
            this.windowId = windowId;
            this.montageInstanceId = montageInstanceId;
            return this;
        }

        /** Whether this side's hits count — by default, whether it is the server. */
        public Attack authority(boolean authority) {
            this.authority = authority;
            return this;
        }

        /** Where the hits go instead of {@link HitEvents#dispatch} — for a test, or a caller with its own rules. */
        public Attack sink(AttackWindow.Sink sink) {
            this.sink = sink == null ? HitEvents::dispatch : sink;
            return this;
        }

        /**
         * The window {@link #open}s lands the steering client's reports as well as what it sweeps — the server's half
         * of a reported window ({@link AttackWindow#takeReports}, doc 32 §10).
         */
        public Attack takeReports() {
            this.takeReports = true;
            return this;
        }

        /**
         * Every hit the window {@link #open}s lands is told to {@code forward} too, from its first — the steering
         * client's half of a reported window ({@link AttackWindow#forwardTo}, doc 32 §10).
         */
        public Attack forwardTo(@Nullable AttackWindow.Forward forward) {
            this.forward = forward;
            return this;
        }

        /** The volumes this attack swings, as they stand. */
        public List<AttackWindow.Source> sources() {
            return List.copyOf(sources);
        }

        // ---- running it ----

        /**
         * A window, begun: every volume borrowed on and primed where it stands. The caller ticks it
         * ({@link AttackWindow#tick}) and must close it on every way it ends. Null when there is nothing to swing, or
         * nowhere to swing it.
         */
        @Nullable
        public AttackWindow open() {
            AttackWindow window = build(sink);
            if (window != null) {
                if (takeReports) {
                    window.takeReports();
                }
                window.forwardTo(forward);
                try {
                    window.begin();
                } catch (RuntimeException | Error e) {
                    // the caller never got the window to close: the leases and a Shape's volume go now
                    window.close();
                    throw e;
                }
            }
            return window;
        }

        /** One overlap, now — everything the volumes are touching where they stand becomes a hit. */
        public List<Hit> overlap() {
            List<Hit> hits = new ArrayList<>(2);
            AttackWindow window = build(collecting(hits));
            if (window != null) {
                try {
                    window.begin(); // primes every source where it stands, which IS the overlap
                } finally {
                    window.close();
                }
            }
            return hits;
        }

        /**
         * One sweep between two points — a thrust, a dash, a projectile's step: each volume, at its own shape and turn,
         * carried from {@code from} to {@code to}.
         */
        public List<Hit> sweep(Vec3 from, Vec3 to) {
            List<Hit> hits = new ArrayList<>(2);
            AttackWindow window = build(collecting(hits));
            if (window != null) {
                try {
                    // not begin(): that overlaps where the volume happens to be, which for a sweep between two points
                    // the caller chose is somewhere else entirely
                    window.hold();
                    window.sweepBetween(from.x, from.y, from.z, to.x, to.y, to.z);
                } finally {
                    window.close();
                }
            }
            return hits;
        }

        private AttackWindow.Sink collecting(List<Hit> into) {
            AttackWindow.Sink to = sink;
            return hit -> {
                into.add(hit);
                to.onHit(hit);
            };
        }

        @Nullable
        private AttackWindow build(AttackWindow.Sink to) {
            if (attacker == null || sources.isEmpty()) {
                for (ColliderComponent volume : carried) {
                    volume.discard();
                }
                return null;
            }
            boolean decides = authority != null ? authority : !attacker.level().isClientSide();
            AttackWindow.Query query = new LevelSweepQuery(
                    attacker.level(),
                    channel.isEmpty() ? CollisionChannels.ATTACK_ID : channel,
                    rules.onlyObjectTypeIds(),
                    new AttackExclusion(attacker, rules.hitSelf, rules.hitVehicle, rules.hitAllies));
            AttackInfo info = new AttackInfo(
                    attacker, tree, name, windowId, montageInstanceId, actions, decides, rules.hitAllies);
            AttackWindow window = new AttackWindow(sources, query, to, info, rules);
            for (ColliderComponent volume : carried) {
                window.own(volume);
            }
            return window;
        }

        /** Where the volumes are looked for: the tree, or every tree the attacker wears. */
        private List<PrefabInstance> trees() {
            if (tree != null) {
                return List.of(tree);
            }
            ESEntityRuntime runtime = attacker == null ? null : ESEntityRuntime.of(attacker);
            return runtime == null ? List.of() : List.copyOf(runtime.all());
        }

        private String describe() {
            if (tree != null) {
                return String.valueOf(tree.prefabRef());
            }
            return attacker == null ? "nothing" : attacker.getType().toShortString();
        }
    }
}
