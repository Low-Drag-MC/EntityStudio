package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab put in a scene, its values set from the Inspector (doc 65 §10.18). Set on this client's copy of its tree as
 * any value the Inspector shows is, then told apart from the prefab and what the mount changes of it said so: here at
 * once, the tree taken as built for it — the same values, no reason to make it again — and on the server, which keeps
 * it with the body and so in the scene.
 */
final class MountAuthoring {

    private MountAuthoring() {}

    /** Whether a value of {@code object} set here is its scene's: one of its prefab's own, on a body in an edit level. */
    static boolean authors(ESObject object) {
        return target(object) != null;
    }

    /**
     * {@code object}'s own properties — its component's data when given — where {@code touched} (what a change of the
     * Inspector's changed), said to be what its mount changes of them as this copy has them now.
     *
     * @param refused why the server would not have them, once it has said; the copy is then made again as it was
     */
    static void changed(
            ESObject object, @Nullable ESComponent component, List<List<String>> touched, Consumer<Component> refused) {
        Target target = target(object);
        CompoundTag source = target == null ? null : target.source(component);
        if (source == null) {
            return;
        }
        MountOverrides next = target.mount
                .overrides()
                .taking(object.uuid(), idOf(component), source, live(object, component), touched);
        send(target, next, true, refused);
    }

    /**
     * Its mount no longer changing {@code path} of it, at, under or above — its value the prefab's again, whatever it
     * is now — the copy made anew from what it changes then.
     */
    static void revert(
            ESObject object, @Nullable ESComponent component, List<String> path, Consumer<Component> refused) {
        Target target = target(object);
        if (target != null) {
            send(target, target.mount.overrides().without(object.uuid(), idOf(component), path), false, refused);
        }
    }

    /** Whether its mount changes {@code path} of it, or anything under or above it; an empty path is any of it. */
    static boolean isOverridden(ESObject object, @Nullable ESComponent component, List<String> path) {
        MountOverrides overrides = overridesOf(object);
        return overrides != null && overrides.isOverridden(object.uuid(), idOf(component), path);
    }

    /** What the mount {@code object} is of changes of its prefab; null when its values are not a scene's. */
    @Nullable
    static MountOverrides overridesOf(ESObject object) {
        Target target = target(object);
        return target == null ? null : target.mount.overrides();
    }

    /**
     * @param asBuilt whether the copy's tree already holds {@code next}: a value set on it is, a value reverted is not
     *                yet — that copy is made again, from the prefab and {@code next}
     */
    private static void send(Target target, MountOverrides next, boolean asBuilt, Consumer<Component> refused) {
        ESMount was = target.mount;
        if (next.equals(was.overrides())) {
            return;
        }
        ESMount now = was.withOverrides(next.after(was.overrides()));
        target.runtime.setAhead(now, asBuilt);
        ServerSide.setOverrides(
                target.body.getId(),
                was.id(),
                now.overrides(),
                answer -> answer.ifPresent(why -> {
                    // the server keeps what it had: this copy's made again from that
                    target.runtime.dropAhead(was.id());
                    refused.accept(why);
                }));
    }

    @Nullable
    private static UUID idOf(@Nullable ESComponent component) {
        return component == null ? null : component.id();
    }

    private static CompoundTag live(ESObject object, @Nullable ESComponent component) {
        return component == null ? object.ownProperties() : component.serialize();
    }

    /**
     * Where a value of {@code object} goes: its body, its mount — as this client has it, ahead of what the server has
     * said back while a change is on its way — and what its tree was made from.
     */
    @Nullable
    private static Target target(ESObject object) {
        PrefabInstance tree = object.tree();
        Entity body = tree == null ? null : tree.host();
        // a player is no object of the scene: what it wears goes with it, not into the scene's file or History
        if (body == null
                || body instanceof Player
                || !body.level().isClientSide()
                || !Sandboxes.is(body.level().dimension(), SandboxPurpose.SCENE_EDIT)) {
            return null;
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(body);
        ESMount mount = runtime == null ? null : runtime.current(object.mountId());
        ESObject template = tree.template();
        ESObject source = template == null ? null : template.findByUuid(object.uuid());
        return mount == null || source == null || !mount.prefab().equals(tree.prefabRef())
                ? null
                : new Target(body, runtime, mount, source);
    }

    private record Target(Entity body, ESEntityRuntime runtime, ESMount mount, ESObject source) {

        /** The prefab's values of that part of it; null for a component it does not have (added since). */
        @Nullable
        CompoundTag source(@Nullable ESComponent component) {
            if (component == null) {
                return source.ownProperties();
            }
            ESComponent own = source.componentById(component.id());
            return own == null ? null : own.serialize();
        }
    }
}
