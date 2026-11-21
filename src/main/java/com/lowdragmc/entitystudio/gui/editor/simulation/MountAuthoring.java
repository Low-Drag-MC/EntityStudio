package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxPurpose;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextArea;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab put in a scene, made the scene's own from the Inspector and the Runtime pane (doc 65 §10.18, §10.19): its
 * values set, components and objects added and taken off. Made on this client's copy of its tree first — a value as
 * any value the Inspector shows is; a part added or taken off by building the tree again from the prefab and what its
 * mount changes then — and said so on the server, which keeps it with the body and so in the scene, a step of its
 * History.
 *
 * <p>A value dragged or typed is said once, when it comes to rest — the pointer let go, the field left, or quiet for a
 * moment — not at every step of the way; before anything else is asked of the server that reads or changes the scene
 * ({@link #sendAll}), at once.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class MountAuthoring {

    /** Quiet this long, a value still being typed is said though its field has the focus. */
    private static final long QUIET_NANOS = 300_000_000L;

    /**
     * Quiet this long, said whatever the pointer seems to be doing: the UI forgets no press it was told of, but a
     * press it never hears let go of — the UI hidden or replaced under it — would hold it back for good.
     */
    private static final long HELD_NANOS = 3_000_000_000L;

    /** A new object's name, as the Hierarchy's Add Child gives it. */
    private static final String NEW_OBJECT = "Object";

    /** What was set and not said yet, by body and mount. */
    private static final Map<Key, Unsaid> UNSAID = new LinkedHashMap<>();

    private MountAuthoring() {}

    /** Whether a value of {@code object} set here is its scene's: one of its prefab's own, on a body in an edit level. */
    public static boolean authors(ESObject object) {
        return target(object) != null;
    }

    /** What the mount {@code object} is of changes of its prefab; null when its values are not a scene's. */
    @Nullable
    public static MountOverrides overridesOf(ESObject object) {
        Target target = target(object);
        return target == null ? null : target.mount.overrides();
    }

    /** Whether its mount changes {@code path} of it, or anything under or above it; an empty path is any of it. */
    static boolean isOverridden(ESObject object, @Nullable ESComponent component, List<String> path) {
        MountOverrides overrides = overridesOf(object);
        return overrides != null && overrides.isOverridden(object.uuid(), idOf(component), path);
    }

    /** Whether {@code component} of {@code object} is one the scene added, not the prefab's. */
    static boolean isAdded(ESObject object, ESComponent component) {
        MountOverrides overrides = overridesOf(object);
        return overrides != null && overrides.isAddedComponent(object.uuid(), component.id());
    }

    /** Whether {@code object} is one the scene added, or under one. */
    static boolean isAdded(ESObject object) {
        MountOverrides overrides = overridesOf(object);
        return overrides != null && overrides.isAddedObject(object.uuid());
    }

    // ---- values ----

    /**
     * {@code object}'s own properties — its component's data when given — where {@code touched} (what a change of the
     * Inspector's changed), said to be what its mount changes of them as this copy has them now. Of a part the scene
     * added, set on what it keeps of it.
     *
     * @param ui      where it was changed: said once the pointer is let go there and no field of it is typed in
     * @param refused why the server would not have them, once it has said; the copy is then made again as it was
     */
    static void changed(
            ESObject object,
            @Nullable ESComponent component,
            List<List<String>> touched,
            @Nullable ModularUI ui,
            Consumer<Component> refused) {
        Target target = target(object);
        if (target == null) {
            return;
        }
        MountOverrides overrides = target.mount.overrides();
        UUID componentId = idOf(component);
        CompoundTag live = component == null ? object.ownProperties() : component.serialize();
        MountOverrides next;
        if (component == null
                ? overrides.isAddedObject(object.uuid())
                : overrides.isAddedComponent(object.uuid(), componentId)) {
            next = overrides.editingAdded(object.uuid(), componentId, live, touched);
        } else {
            CompoundTag source = target.source(object, component);
            if (source == null) {
                return;
            }
            next = overrides.taking(object.uuid(), componentId, source, live, touched);
        }
        // set on a tree made again since (an Inspector a frame behind): the one there now is made again for it
        if (setAhead(target, next, target.current)) {
            Key key = new Key(target.body.getId(), target.mount.id());
            UNSAID.put(key, new Unsaid(target, refused, new WeakReference<>(ui), System.nanoTime()));
            if (atRest(ui)) {
                say(key);
            }
        }
    }

    /**
     * Its mount no longer changing {@code path} of it, at, under or above — its value the prefab's again, whatever it
     * is now — the copy made anew from what it changes then.
     */
    static void revert(
            ESObject object, @Nullable ESComponent component, List<String> path, Consumer<Component> refused) {
        revert(object, object.uuid(), idOf(component), path, refused);
    }

    /** As above, for {@code target}'s part of the tree {@code anyObject} is in: what the overrides list reverts. */
    static void revert(
            ESObject anyObject, UUID target, @Nullable UUID component, List<String> path, Consumer<Component> refused) {
        Target on = target(anyObject);
        if (on != null) {
            change(on, on.mount.overrides().without(target, component, path), null, refused);
        }
    }

    // ---- parts ----

    /**
     * A new component of {@code type} made as {@code made} makes it, put on {@code object} after its last one, with the
     * companions its kind asks for that the object does not have yet — as the prefab's Inspector adds one.
     */
    static void addComponent(
            ESObject object, ESComponentType type, Supplier<? extends ESComponent> made, Consumer<Component> refused) {
        Target target = target(object);
        ESComponent component = target == null ? null : made.get();
        if (component == null) {
            return;
        }
        List<ESComponent> on = object.components();
        UUID after = on.isEmpty() ? null : on.getLast().id();
        MountOverrides next =
                target.mount.overrides().addingComponent(object.uuid(), after, ESObject.writeComponent(component));
        after = component.id();
        for (String companionId : type.companions()) {
            if (on.stream().anyMatch(c -> c.type().equals(companionId))) {
                continue;
            }
            ESComponent companion = ESComponents.create(companionId);
            if (companion != null) {
                next = next.addingComponent(object.uuid(), after, ESObject.writeComponent(companion));
                after = companion.id();
            }
        }
        change(target, next, new Step("es.scene.history.add_component", type.displayName()), refused);
    }

    /** {@code component} taken off {@code object}: one the scene added is gone, one of the prefab's kept as removed. */
    public static void removeComponent(ESObject object, ESComponent component, Consumer<Component> refused) {
        Target target = target(object);
        if (target == null) {
            return;
        }
        MountOverrides overrides = target.mount.overrides();
        MountOverrides next;
        if (overrides.isAddedComponent(object.uuid(), component.id())) {
            next = overrides.withoutAddedComponent(object.uuid(), component.id());
        } else if (target.prefabHas(object.uuid(), component.id())) {
            next = overrides.removingComponent(object.uuid(), component.id());
        } else {
            // put on by the running tree itself: neither the prefab's nor the scene's to take off
            return;
        }
        change(
                target,
                next,
                new Step(
                        "es.scene.history.remove_component",
                        component.componentType().displayName()),
                refused);
    }

    /**
     * The component the scene added to {@code object}, on the tree {@code anyObject} is in, taken off — the overrides
     * list's Revert of it; nothing of the prefab's, should it be gone already.
     *
     * @param named its kind's name, for the History
     */
    static void revertAddedComponent(
            ESObject anyObject, UUID object, UUID component, String named, Consumer<Component> refused) {
        Target target = target(anyObject);
        if (target != null) {
            change(
                    target,
                    target.mount.overrides().withoutAddedComponent(object, component),
                    new Step("es.scene.history.remove_component", named),
                    refused);
        }
    }

    /**
     * The prefab's component {@code removed} of {@code object}, on the tree {@code anyObject} is in, back as it is — or,
     * the prefab having none such any more, its removal forgotten.
     */
    static void restoreComponent(ESObject anyObject, UUID object, UUID removed, Consumer<Component> refused) {
        Target target = target(anyObject);
        if (target == null) {
            return;
        }
        ESObject source = target.template.findByUuid(object);
        ESComponent was = source == null ? null : source.componentById(removed);
        change(
                target,
                target.mount.overrides().restoringComponent(object, removed),
                new Step(
                        "es.scene.history.restore_component",
                        was == null
                                ? "es.scene.overrides.gone"
                                : was.componentType().displayName()),
                refused);
    }

    /** A new, empty object put under {@code parent}, last. @return its id; null when it is no part of a scene's */
    @Nullable
    public static UUID addChild(ESObject parent, Consumer<Component> refused) {
        Target target = target(parent);
        if (target == null) {
            return null;
        }
        ESObject child = new ESObject(NEW_OBJECT);
        List<ESObject> children = parent.childObjects();
        UUID after = children.isEmpty() ? null : children.getLast().uuid();
        change(
                target,
                target.mount.overrides().addingObject(parent.uuid(), after, child.serialize()),
                new Step("es.scene.history.add_object", NEW_OBJECT),
                refused);
        return child.uuid();
    }

    /** Whether {@code object} can be taken out: not its tree's top — that is the mount's, taken off on its own row. */
    public static boolean removable(ESObject object) {
        Target target = target(object);
        return target != null && object.parent() != null;
    }

    /**
     * {@code object} taken out with what is under it: one the scene added is gone, one of the prefab's kept as removed.
     * Never the prefab's top: that is the mount's.
     */
    public static void removeObject(ESObject object, Consumer<Component> refused) {
        Target target = target(object);
        if (target == null || object.parent() == null) {
            return;
        }
        MountOverrides overrides = target.mount.overrides();
        ESObject source = target.template.findByUuid(object.uuid());
        MountOverrides next;
        if (overrides.isAddedObject(object.uuid())) {
            next = overrides.withoutAddedObject(object.uuid());
        } else if (source != null && source.parent() != null) {
            Set<UUID> prefabSubtree = new HashSet<>();
            source.forEachInSubtree(part -> prefabSubtree.add(part.uuid()));
            next = overrides.removingObject(object.uuid(), prefabSubtree);
        } else {
            return;
        }
        change(target, next, new Step("es.scene.history.remove_object", object.name()), refused);
    }

    /**
     * The object the scene added, of the tree {@code anyObject} is in, taken out — the overrides list's Revert of it;
     * nothing of the prefab's, should it be gone already.
     */
    static void revertAddedObject(ESObject anyObject, UUID object, String named, Consumer<Component> refused) {
        Target target = target(anyObject);
        if (target != null) {
            change(
                    target,
                    target.mount.overrides().withoutAddedObject(object),
                    new Step("es.scene.history.remove_object", named),
                    refused);
        }
    }

    /**
     * The prefab's object {@code removed}, taken out of the tree {@code anyObject} is in, back as the prefab has it — or,
     * the prefab having none such any more, its removal forgotten.
     */
    static void restoreObject(ESObject anyObject, UUID removed, Consumer<Component> refused) {
        Target target = target(anyObject);
        if (target == null) {
            return;
        }
        ESObject was = target.template.findByUuid(removed);
        change(
                target,
                target.mount.overrides().restoringObject(removed),
                new Step("es.scene.history.restore_object", was == null ? "es.scene.overrides.gone" : was.name()),
                refused);
    }

    /** Nothing of the prefab changed any more, on the tree {@code anyObject} is in: Revert All. */
    static void revertAll(ESObject anyObject, Consumer<Component> refused) {
        Target target = target(anyObject);
        if (target != null) {
            change(
                    target,
                    target.mount.overrides().cleared(),
                    new Step("es.scene.history.revert_all", PrefabLoader.displayName(target.mount.prefab())),
                    refused);
        }
    }

    /**
     * What the overrides list shows of the tree {@code anyObject} is in: its prefab, what its mount changes, the tree as
     * built and the prefab's own. Null when it is no scene's.
     */
    @Nullable
    static Mounted mounted(ESObject anyObject) {
        Target target = target(anyObject);
        if (target == null) {
            return null;
        }
        ESObject root = anyObject;
        while (root.parent() != null) {
            root = root.parent();
        }
        return new Mounted(target.mount.prefab(), target.mount.overrides(), root, target.template);
    }

    /** See {@link #mounted}. */
    record Mounted(ResourceLocation prefab, MountOverrides overrides, ESObject root, ESObject template) {}

    // ---- what is said, and when ----

    /** What the server is told with a change: its History step's name. */
    private record Step(String key, String arg) {}

    private record Key(int body, String mount) {}

    private record Unsaid(Target target, Consumer<Component> refused, WeakReference<ModularUI> ui, long since) {}

    /**
     * Every change set and not said yet said now: before anything else is asked of the server that reads or changes
     * the scene — saving it, simulating it, its History, leaving it — which would otherwise not have it.
     */
    public static void sendAll() {
        for (Key key : List.copyOf(UNSAID.keySet())) {
            say(key);
        }
    }

    /** A change set on the copy, said at once — a part added or taken off, a value reverted — with what is unsaid. */
    private static void change(Target target, MountOverrides next, @Nullable Step step, Consumer<Component> refused) {
        if (setAhead(target, next, false)) {
            UNSAID.remove(new Key(target.body.getId(), target.mount.id()));
            post(target, step, refused);
        }
    }

    /**
     * {@code next} as this client's copy has it from now on, the server to be told: the tree taken as built for it when
     * {@code asBuilt} — a value set on it is — else made again for it.
     */
    private static boolean setAhead(Target target, MountOverrides next, boolean asBuilt) {
        ESMount was = target.mount;
        if (next.equals(was.overrides())) {
            return false;
        }
        target.runtime.setAhead(was.withOverrides(next.after(was.overrides())), asBuilt);
        return true;
    }

    private static void say(Key key) {
        Unsaid unsaid = UNSAID.remove(key);
        if (unsaid != null) {
            post(unsaid.target, null, unsaid.refused);
        }
    }

    /** The mount as this client has it now, said to the server. */
    private static void post(Target target, @Nullable Step step, Consumer<Component> refused) {
        String mountId = target.mount.id();
        ESMount now = target.runtime.current(mountId);
        if (now == null || target.body.isRemoved()) {
            return;
        }
        ServerSide.setOverrides(
                target.body.getId(),
                mountId,
                now.overrides(),
                step == null ? null : step.key,
                step == null ? "" : step.arg,
                answer -> answer.ifPresent(why -> {
                    // the server keeps what it had: this copy's made again from that
                    target.runtime.dropAhead(mountId);
                    refused.accept(why);
                }));
    }

    /** The pointer let go and no field typed in, where it was changed. */
    private static boolean atRest(@Nullable ModularUI ui) {
        if (ui == null) {
            return true;
        }
        UIElement focused = ui.getFocusedElement();
        return ui.getLastMouseDownButton() == -1 && !(focused instanceof TextField || focused instanceof TextArea);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (UNSAID.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        for (Map.Entry<Key, Unsaid> entry : List.copyOf(UNSAID.entrySet())) {
            Unsaid unsaid = entry.getValue();
            ModularUI ui = unsaid.ui.get();
            boolean held = ui != null && ui.getLastMouseDownButton() != -1;
            long quiet = now - unsaid.since;
            if (quiet >= HELD_NANOS || !held && (atRest(ui) || quiet >= QUIET_NANOS)) {
                say(entry.getKey());
            }
        }
    }

    /** Said before the world goes, as far as it still listens. */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        sendAll();
        UNSAID.clear();
    }

    @Nullable
    private static UUID idOf(@Nullable ESComponent component) {
        return component == null ? null : component.id();
    }

    /**
     * Where a change of {@code object} goes: its body, its mount — as this client has it, ahead of what the server has
     * said back while a change is on its way — and what its tree was made from. Null unless it is the prefab's own, or
     * a part the scene added to it, in the edit level of the scene this client edits.
     */
    @Nullable
    private static Target target(ESObject object) {
        PrefabInstance tree = object.tree();
        Entity body = tree == null ? null : tree.host();
        // a player is no object of the scene: what it wears goes with it, not into the scene's file or History
        if (body == null
                || body instanceof Player
                || !body.level().isClientSide()
                || !Sandboxes.is(body.level().dimension(), SandboxPurpose.SCENE_EDIT)
                || !editsScene()) {
            return null;
        }
        ESEntityRuntime runtime = ESEntityRuntime.of(body);
        ESMount mount = runtime == null ? null : runtime.current(object.mountId());
        ESObject template = tree.template();
        if (mount == null || template == null || !mount.prefab().equals(tree.prefabRef())) {
            return null;
        }
        boolean ours =
                template.findByUuid(object.uuid()) != null || mount.overrides().isAddedObject(object.uuid());
        return ours
                ? new Target(body, runtime, mount, template, ESEntityRuntime.instance(body, object.mountId()) == tree)
                : null;
    }

    /**
     * Whether this client edits a scene, on the server in this process — the one it tells ({@link ServerSide}). An edit
     * level is then its own: a LAN guest standing in the host's would change their own copy alone.
     */
    private static boolean editsScene() {
        return SceneEditState.editing() && Minecraft.getInstance().getSingleplayerServer() != null;
    }

    /** @param current whether the object's tree is the one its body has now, not one made again since */
    private record Target(Entity body, ESEntityRuntime runtime, ESMount mount, ESObject template, boolean current) {

        /** Whether the prefab's own {@code object} carries {@code component}. */
        boolean prefabHas(UUID object, UUID component) {
            ESObject own = template.findByUuid(object);
            return own != null && own.componentById(component) != null;
        }

        /** The prefab's values of that part of an object of its own; null for a component it does not have. */
        @Nullable
        CompoundTag source(ESObject object, @Nullable ESComponent component) {
            ESObject own = template.findByUuid(object.uuid());
            if (own == null) {
                return null;
            }
            if (component == null) {
                return own.ownProperties();
            }
            ESComponent ownComponent = own.componentById(component.id());
            return ownComponent == null ? null : ownComponent.serialize();
        }
    }
}
