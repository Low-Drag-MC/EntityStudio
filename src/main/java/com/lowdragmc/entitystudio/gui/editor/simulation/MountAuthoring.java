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
import net.minecraft.locale.Language;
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
 * A prefab put in a scene, made the scene's own from the Inspector and the Runtime pane (doc 65 §10.18, §10.19): values
 * set, components and objects added and taken off. Each change is made on this client's copy of the tree first (a
 * value in place; a part by rebuilding the tree from the prefab and the new overrides), then sent to the server, which
 * keeps it with the body as a step of the scene's History.
 *
 * <p>A value dragged or typed is sent once it comes to rest (pointer let go, field left, or quiet a moment), not at
 * every step. {@link #sendAll} sends at once: call it before anything else asks the server to read or change the scene.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class MountAuthoring {

    /** Quiet this long, a value still being typed is sent though its field has the focus. */
    private static final long QUIET_NANOS = 300_000_000L;

    /**
     * Quiet this long, sent whatever the pointer seems to be doing: a press the UI never hears let go of (the UI hidden
     * or replaced under it) would hold it back for good.
     */
    private static final long HELD_NANOS = 3_000_000_000L;

    /** As the Hierarchy's Add Child names one. */
    private static final String NEW_OBJECT = "Object";

    /** Set on the copy and not sent yet, by body and mount. */
    private static final Map<Key, Unsaid> UNSAID = new LinkedHashMap<>();

    private MountAuthoring() {}

    /** Whether a value set on {@code object} is its scene's: one of its prefab's own, on a body in an edit level. */
    public static boolean authors(ESObject object) {
        return target(object) != null;
    }

    /** The overrides of the mount {@code object} is in; null when its values are not a scene's. */
    @Nullable
    public static MountOverrides overridesOf(ESObject object) {
        Target target = target(object);
        return target == null ? null : target.mount.overrides();
    }

    /** Whether its mount overrides {@code path}, or anything under or above it; an empty path is any of it. */
    static boolean isOverridden(ESObject object, @Nullable ESComponent component, List<String> path) {
        MountOverrides overrides = overridesOf(object);
        return overrides != null && overrides.isOverridden(object.uuid(), idOf(component), path);
    }

    static boolean isAdded(ESObject object, ESComponent component) {
        MountOverrides overrides = overridesOf(object);
        return overrides != null && overrides.isAddedComponent(object.uuid(), component.id());
    }

    /** Whether the scene added it or an object above it. */
    static boolean isAdded(ESObject object) {
        MountOverrides overrides = overridesOf(object);
        return overrides != null && overrides.isAddedObject(object.uuid());
    }

    // ---- values ----

    /**
     * The paths {@code touched} of {@code object}'s own properties, or of {@code component}'s data, made overrides with
     * their values as this copy has them now. On a part the scene added, its saved data is edited instead.
     *
     * @param ui      where it was changed: sent once the pointer is let go there and no text field of it has focus
     * @param refused why the server would not take it, once it answers; the copy is then rebuilt from the server's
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
        // set on a tree rebuilt since (an Inspector a frame behind): the current one is rebuilt with it
        if (setAhead(target, next, target.current)) {
            Key key = new Key(target.body.getId(), target.mount.id());
            UNSAID.put(key, new Unsaid(target, refused, new WeakReference<>(ui), System.nanoTime()));
            if (atRest(ui)) {
                say(key);
            }
        }
    }

    /** The overrides at, under or above {@code path} dropped, the value the prefab's again; the copy is rebuilt. */
    static void revert(
            ESObject object, @Nullable ESComponent component, List<String> path, Consumer<Component> refused) {
        revert(object, object.uuid(), idOf(component), path, refused);
    }

    /** As above, for {@code target} in the tree {@code anyObject} is in: the overrides list's Revert. */
    static void revert(
            ESObject anyObject, UUID target, @Nullable UUID component, List<String> path, Consumer<Component> refused) {
        Target on = target(anyObject);
        if (on != null) {
            change(on, on.mount.overrides().without(target, component, path), null, refused);
        }
    }

    // ---- parts ----

    /**
     * A new component put on {@code object} after its last one, with the companions its type asks for that the object
     * lacks, as the prefab Inspector adds one.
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
        change(target, next, new Step("es.scene.history.add_component", historyName(type)), refused);
    }

    /**
     * A kind's name as the History is handed it, which reads it as a key ({@code SceneSession.stepMade}): its key where
     * the language has one, so the entry follows a change of language, else its label, not its id.
     */
    static String historyName(ESComponentType type) {
        return Language.getInstance().has(type.displayName())
                ? type.displayName()
                : type.label().getString();
    }

    /** One the scene added is dropped; one of the prefab's is recorded as removed. */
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
                new Step("es.scene.history.remove_component", historyName(component.componentType())),
                refused);
    }

    /**
     * The overrides list's Revert of a component the scene added, in the tree {@code anyObject} is in.
     *
     * @param named its type's name, for the History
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

    /** The prefab's component {@code removed} back, or just its removal forgotten if the prefab no longer has it. */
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
                        was == null ? "es.scene.overrides.gone" : historyName(was.componentType())),
                refused);
    }

    /** A new, empty last child of {@code parent}. @return its id; null when it is no part of a scene's */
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

    /** A scene's, and not the tree's top: that is the mount, taken off on its own row. */
    public static boolean removable(ESObject object) {
        Target target = target(object);
        return target != null && object.parent() != null;
    }

    /**
     * {@code object} and its subtree taken out: one the scene added is dropped, one of the prefab's recorded as
     * removed. Never the tree's top.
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

    /** The overrides list's Revert of an object the scene added, in the tree {@code anyObject} is in. */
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

    /** The prefab's object {@code removed} back, or just its removal forgotten if the prefab no longer has it. */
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

    /** What the overrides list shows of the tree {@code anyObject} is in; null when it is no scene's. */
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

    /**
     * @param root     the tree as built
     * @param template the prefab's own
     */
    record Mounted(ResourceLocation prefab, MountOverrides overrides, ESObject root, ESObject template) {}

    // ---- sending ----

    /** The name of the History step a change makes. */
    private record Step(String key, String arg) {}

    private record Key(int body, String mount) {}

    private record Unsaid(Target target, Consumer<Component> refused, WeakReference<ModularUI> ui, long since) {}

    /**
     * Everything not sent yet, sent now. Call before anything else asks the server to read or change the scene (saving,
     * simulating, its History, leaving it), which would otherwise miss it.
     */
    public static void sendAll() {
        for (Key key : List.copyOf(UNSAID.keySet())) {
            say(key);
        }
    }

    /**
     * A part added or removed, or a value reverted: set on the copy and sent at once, with any unsent value of the same
     * mount.
     */
    private static void change(Target target, MountOverrides next, @Nullable Step step, Consumer<Component> refused) {
        if (setAhead(target, next, false)) {
            UNSAID.remove(new Key(target.body.getId(), target.mount.id()));
            post(target, step, refused);
        }
    }

    /**
     * {@code next} set on this client's copy ahead of the server: the tree kept as built when {@code asBuilt} (a value
     * was set on it), else rebuilt. @return false when nothing changes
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

    /** Sends the mount as this client has it now. */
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
                    // the server keeps what it had: this copy is rebuilt from that
                    target.runtime.dropAhead(mountId);
                    refused.accept(why);
                }));
    }

    /** No button held and no text field focused in {@code ui}; true for no ui. */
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

    /** Sent before the world goes, as far as it still listens. */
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
     * Where a change of {@code object} goes: its body, its mount as this client has it (ahead of the server while a
     * change is on its way) and the prefab its tree was built from. Null unless it is the prefab's own or a part the
     * scene added, in the edit level of the scene this client edits.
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
     * Editing a scene on the server in this process, which {@link ServerSide} talks to: a LAN guest standing in the
     * host's edit level would change only their own copy.
     */
    private static boolean editsScene() {
        return SceneEditState.editing() && Minecraft.getInstance().getSingleplayerServer() != null;
    }

    /** @param current whether the object's tree is the one its body has now, not one rebuilt since */
    private record Target(Entity body, ESEntityRuntime runtime, ESMount mount, ESObject template, boolean current) {

        boolean prefabHas(UUID object, UUID component) {
            ESObject own = template.findByUuid(object);
            return own != null && own.componentById(component) != null;
        }

        /** The prefab's own values of that part; null for an object or component it does not have. */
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
