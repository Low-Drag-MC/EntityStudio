package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Collision Window — a window on a clip or montage during which some of the prefab's volumes are on (doc 41 §11.1): a
 * shield raised for the guard, a grab volume for the frames of a grab, a trigger that only exists in the air.
 *
 * <p>Which volumes: those on the object called {@link #under} and below it, of one of {@link #objectTypes} —
 * {@link ColliderComponent#find}, the answer an Attack Window's Volumes mode gets for the same two settings.
 *
 * <p>Borrowed, not switched (doc 41 §4.3): each volume is leased on at the window's start and the lease given back at
 * its end, whichever way the window closes, an interrupted montage included. Two windows over one shield (a guard
 * blending into another) cannot switch each other off, and a script that wrote the switch meanwhile keeps what it
 * wrote.
 *
 * <p>Local on every side that plays the animation, as a volume's switch is: the server plays the montage and lights
 * its shield, the client that predicts it and the ones that replicate it light theirs.
 *
 * <p>Unreal has no such notify: every project writes one on {@code UAnimNotifyState} with {@code SetCollisionEnabled}
 * in {@code NotifyBegin} / {@code NotifyEnd}, and inherits the bug the lease is for — of two overlapping windows, the
 * first to end switches the volume off under the second.
 */
public final class CollisionWindowNotify extends ConfiguredStateNotify<List<Subscription>> {

    public static final String ID = "es:collision_window";
    public static final NotifyType<CollisionWindowNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, CollisionWindowNotify::new)
                    .color(0xFF4A90E2)
                    .build());

    /** The object whose volumes are lit, with everything below it; empty is the whole prefab. */
    @Configurable(name = "es.notify.collision.under", tips = "es.notify.collision.under.tips")
    private BoneName under = BoneName.EMPTY;

    /** Only volumes of these object types; empty for any. */
    @Configurable(name = "es.notify.collision.object_types", tips = "es.notify.collision.object_types.tips")
    private List<ChannelName> objectTypes = new ArrayList<>();

    /**
     * Whether the volumes of the prefabs worn with this one count too — a shield mounted beside the body that a guard
     * montage on the body raises ({@link ColliderComponent#findWorn}). This prefab alone by default, as before.
     */
    @Configurable(name = "es.notify.collision.scope", tips = "es.notify.collision.scope.tips")
    private AttackNotify.VolumeScope scope = AttackNotify.VolumeScope.THIS_PREFAB;

    public CollisionWindowNotify() {}

    public AttackNotify.VolumeScope scope() {
        return scope;
    }

    public void setScope(@Nullable AttackNotify.VolumeScope scope) {
        this.scope = scope == null ? AttackNotify.VolumeScope.THIS_PREFAB : scope;
    }

    public CollisionWindowNotify(String under) {
        setUnder(under);
    }

    public String under() {
        return under.name();
    }

    public void setUnder(@Nullable String objectName) {
        under = BoneName.of(objectName);
    }

    /** The object types it lights, as ids; empty for any. */
    public List<String> objectTypes() {
        List<String> ids = new ArrayList<>(objectTypes.size());
        for (ChannelName type : objectTypes) {
            if (!type.id().isEmpty()) {
                ids.add(type.id());
            }
        }
        return ids;
    }

    public void setObjectTypes(String... ids) {
        objectTypes = new ArrayList<>(ids.length);
        for (String id : ids) {
            objectTypes.add(ChannelName.of(id));
        }
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /** The bar reads the object it lights, so a timeline of windows reads as what the body is doing. */
    @Override
    public String label() {
        return under.name();
    }

    @Override
    public boolean canRelabel() {
        return true;
    }

    /** Typing on the bar names the object. */
    @Override
    public boolean relabel(String label) {
        String next = label == null ? "" : label.trim();
        if (next.equals(under.name())) {
            return false;
        }
        setUnder(next);
        return true;
    }

    @Override
    @Nullable
    public List<Subscription> begin(NotifyContext ctx) {
        PrefabInstance tree = ctx.host() instanceof ESObject owner ? owner.tree() : null;
        if (tree == null) {
            return null;
        }
        List<ColliderComponent> volumes = scope == AttackNotify.VolumeScope.WORN
                ? ColliderComponent.findWorn(tree, under.name(), objectTypes())
                : ColliderComponent.find(tree, under.name(), objectTypes());
        if (volumes.isEmpty()) {
            // said once per window and prefab: a window that lights nothing looks exactly like a shield
            // that does not work, and this is the only thing that can say why
            WarnOnce.warn(
                    "collision-window-nothing-" + ctx.sourceName() + "-" + under.name() + "-" + tree.prefabRef(),
                    "a Collision Window on '{}' found no volume under '{}'{} on {} — it lights nothing",
                    ctx.sourceName(),
                    under.name(),
                    objectTypes.isEmpty() ? "" : " of " + objectTypes(),
                    tree.prefabRef());
            return null;
        }
        List<Subscription> held = new ArrayList<>(volumes.size() + 1);
        List<AnimationBlueprintComponent> posers = new ArrayList<>(1);
        for (ColliderComponent volume : volumes) {
            held.add(volume.lease()::close);
            // a shield on the arm is somewhere on the server only while the body is posed there: held for the window,
            // as an attack window holds its blade's (AttackWindow.hold)
            AnimationBlueprintComponent poser =
                    AnimationBlueprintComponent.serverPoserOf(PoseSourceComponent.poseCarrying(volume.owner()));
            if (poser != null && !posers.contains(poser)) {
                posers.add(poser);
                held.add(poser.requestServerPose());
            }
        }
        return held;
    }

    /** Gives back exactly what it borrowed — not whatever the name finds now. */
    @Override
    public void end(NotifyContext ctx, @Nullable List<Subscription> held) {
        if (held != null) {
            for (Subscription each : held) {
                each.close();
            }
        }
    }
}
