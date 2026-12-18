package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.BodyEvents;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.jetbrains.annotations.Nullable;

/**
 * An entity's life, told to whoever listens (doc 90): it leaving play and why, it being destroyed, and the trees of
 * its mounts being built and released. The first two are Unreal's actor delegates {@code OnEndPlay} and
 * {@code OnDestroyed}; the mount events are ours, Unreal having no mounts.
 *
 * <p>Any entity can be listened to, a vanilla one too: its delegates are in its {@link Body}'s, made on the first
 * subscription. One that carries no tree is watched while somebody listens for its end ({@link #watch}), since a chunk
 * unloading removes an entity without a second event.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class EntityLifecycle {

    /**
     * Why an entity left play.
     *
     * @implNote Unreal's {@code EEndPlayReason}, value for value.
     */
    public enum EndPlayReason {
        /** Killed or thrown away; on a client, taken away by the server, or out of its sight. */
        DESTROYED,
        /** Moved to another dimension, or its dimension went away; on a client, the player changed dimension. */
        LEVEL_TRANSITION,
        /** A simulation or a scene being edited ended. */
        END_PLAY_IN_EDITOR,
        /** Its chunk unloaded, or it left with a player logging out: saved, and back when the chunk is. */
        REMOVED_FROM_WORLD,
        /** The server is stopping; on a client, the player left the world. */
        QUIT
    }

    /** Why a mount's tree was released. */
    public enum MountReleaseReason {
        /** The mount was taken off. */
        UNMOUNTED,
        /** The mount was pointed at another prefab, or its values changed: a new tree is built in its place. */
        REPLACED,
        /** The entity left play ({@link #ON_END_PLAY}), and every tree with it. */
        ENTITY_ENDED,
        /** The prefabs were reloaded, in the editor: the same mount is built again from the library. */
        RELOADED
    }

    /** One entity leaving play. */
    public record EndPlay(Entity entity, EndPlayReason reason) {}

    /** One entity destroyed. */
    public record Destroyed(Entity entity) {}

    /** A mount's tree built: {@code root} is the tree's root object. */
    public record MountBuilt(Entity entity, String mount, String prefab, ESObject root) {}

    /** A mount's tree about to be released: {@code root} still stands, its components still running. */
    public record MountReleased(Entity entity, String mount, String prefab, ESObject root, MountReleaseReason reason) {}

    /**
     * The entity left play: killed, thrown away, unloaded, moved to another dimension, the game ended. Told before its
     * trees are released, so a script on one of them still hears it.
     *
     * @implNote Unreal's {@code AActor::OnEndPlay}, broadcast in {@code AActor::EndPlay} after the actor's own
     *     {@code ReceiveEndPlay} and before its components end.
     */
    public static final ESEvent<Entity, EndPlay> ON_END_PLAY = ESEvent.builder(
                    "es:entity/end_play", "es.event.entity.end_play", Entity.class, EndPlay.class)
            .docs("es.event.entity.end_play")
            .category("es.event.category.lifecycle")
            .providedBy("es.event.provider.entity")
            .side(ESEvent.Side.BOTH)
            .subscriber((entity, listener) -> Body.of(entity).onEndPlay(listener::accept))
            .locator(ESEventLocators.hostEntity())
            .param("entity", Entity.class, "es.event.param.entity", EndPlay::entity)
            .param("reason", EndPlayReason.class, "es.event.param.end_play_reason", EndPlay::reason)
            .build();

    /**
     * The entity was destroyed — killed or thrown away, not unloaded. Told right after {@link #ON_END_PLAY}, while its
     * trees still stand.
     *
     * @implNote Unreal's {@code AActor::OnDestroyed}, broadcast after {@code RouteEndPlay(Destroyed)}; never for a
     *     level streamed out, a travel, a quit or the end of play in the editor. Unreal's components have had their
     *     {@code EndPlay} by then and ours are still running: a script here is a component standing in for the
     *     actor's own blueprint, which hears its {@code ReceiveDestroyed}.
     */
    public static final ESEvent<Entity, Destroyed> ON_DESTROYED = ESEvent.builder(
                    "es:entity/destroyed", "es.event.entity.destroyed", Entity.class, Destroyed.class)
            .docs("es.event.entity.destroyed")
            .category("es.event.category.lifecycle")
            .providedBy("es.event.provider.entity")
            .side(ESEvent.Side.BOTH)
            .subscriber((entity, listener) -> Body.of(entity).onDestroyed(listener::accept))
            .locator(ESEventLocators.hostEntity())
            .param("entity", Entity.class, "es.event.param.entity", Destroyed::entity)
            .build();

    /**
     * One of the entity's mounts has its tree built on this machine: put on, pointed at another prefab, or built again
     * after a reload. Told once the tick's building is done, so the entity's other mounts are built too. The new
     * tree's scripts have not begun yet; they begin on its first tick.
     */
    public static final ESEvent<Entity, MountBuilt> ON_MOUNT_BUILT = ESEvent.builder(
                    "es:entity/mount_built", "es.event.entity.mount_built", Entity.class, MountBuilt.class)
            .docs("es.event.entity.mount_built")
            .category("es.event.category.lifecycle")
            .providedBy("es.event.provider.entity")
            .side(ESEvent.Side.BOTH)
            .subscriber((entity, listener) -> Body.of(entity).onMountBuilt(listener::accept))
            .locator(ESEventLocators.hostEntity())
            .param("entity", Entity.class, "es.event.param.entity", MountBuilt::entity)
            .param("mount", String.class, "es.event.param.mount", MountBuilt::mount)
            .param("prefab", String.class, "es.event.param.prefab", MountBuilt::prefab)
            .param("root", ESObject.class, "es.event.param.root", MountBuilt::root)
            .filter("mount", "es.event.filter.mount", TypeHandles.STRING, (mount, built) -> mount.equals(built.mount()))
            .build();

    /**
     * One of the entity's mounts is about to have its tree released on this machine: taken off, pointed at another
     * prefab, the entity leaving play, a reload. Told while the tree still stands.
     */
    public static final ESEvent<Entity, MountReleased> ON_MOUNT_RELEASED = ESEvent.builder(
                    "es:entity/mount_released", "es.event.entity.mount_released", Entity.class, MountReleased.class)
            .docs("es.event.entity.mount_released")
            .category("es.event.category.lifecycle")
            .providedBy("es.event.provider.entity")
            .side(ESEvent.Side.BOTH)
            .subscriber((entity, listener) -> Body.of(entity).onMountReleased(listener::accept))
            .locator(ESEventLocators.hostEntity())
            .param("entity", Entity.class, "es.event.param.entity", MountReleased::entity)
            .param("mount", String.class, "es.event.param.mount", MountReleased::mount)
            .param("prefab", String.class, "es.event.param.prefab", MountReleased::prefab)
            .param("root", ESObject.class, "es.event.param.root", MountReleased::root)
            .param("reason", MountReleaseReason.class, "es.event.param.mount_release_reason", MountReleased::reason)
            .filter(
                    "mount",
                    "es.event.filter.mount",
                    TypeHandles.STRING,
                    (mount, released) -> mount.equals(released.mount()))
            .build();

    /**
     * Set from {@code ServerStoppingEvent}: every end on the server from then on is the game ending. Static, as the
     * server is one per process; reset as the next one starts.
     */
    private static volatile boolean serverStopping;

    /** Set while this client is leaving the world, from its logging out until it joins one again. */
    private static volatile boolean clientQuitting;

    private EntityLifecycle() {}

    // ---- telling ----

    /**
     * Tells {@code entity}'s listeners it left play, then that it was destroyed if that is why. Before its trees are
     * released, so a script on one hears both. Once: a later end on another path (the level unloading over an entity
     * already removed, a watched entity that also carries trees) is not told again.
     */
    public static void ended(Entity entity, EndPlayReason reason) {
        BodyEvents events = Body.events(entity);
        if (events == null || events.endPlayTold) {
            return;
        }
        events.endPlayTold = true;
        events.endPlay.broadcast(new EndPlay(entity, reason));
        if (reason == EndPlayReason.DESTROYED) {
            events.destroyed.broadcast(new Destroyed(entity));
        }
    }

    static void mountBuilt(Entity entity, ESMount mount, PrefabInstance tree) {
        BodyEvents events = Body.events(entity);
        if (events != null) {
            events.mountBuilt.broadcast(
                    new MountBuilt(entity, mount.id(), mount.prefab().toString(), tree.root()));
        }
    }

    static void mountReleased(
            Entity entity, String mountId, @Nullable ESMount mount, PrefabInstance tree, MountReleaseReason reason) {
        BodyEvents events = Body.events(entity);
        if (events != null) {
            String prefab = mount == null ? "" : mount.prefab().toString();
            events.mountReleased.broadcast(new MountReleased(entity, mountId, prefab, tree.root(), reason));
        }
    }

    // ---- why ----

    /** Why {@code entity}, removed from its level, left play. */
    public static EndPlayReason reasonFor(Entity entity) {
        Level level = entity.level();
        if (quitting(level)) {
            return EndPlayReason.QUIT;
        }
        // the sandbox draining its chunks as it closes: what goes then goes because the simulation ended
        if (level instanceof SandboxLevel sandbox && sandbox.isClosing()) {
            return EndPlayReason.END_PLAY_IN_EDITOR;
        }
        Entity.RemovalReason removal = entity.getRemovalReason();
        if (removal == null) {
            return reasonForLevel(level);
        }
        return switch (removal) {
            case KILLED, DISCARDED -> EndPlayReason.DESTROYED;
            case UNLOADED_TO_CHUNK, UNLOADED_WITH_PLAYER -> EndPlayReason.REMOVED_FROM_WORLD;
            case CHANGED_DIMENSION -> EndPlayReason.LEVEL_TRANSITION;
        };
    }

    /**
     * Why everything in {@code level}, which is going away, left play: the game ending, a simulation or scene edit
     * ending (a client leaves a sandbox only so), otherwise the dimension changing under it.
     */
    public static EndPlayReason reasonForLevel(Level level) {
        if (quitting(level)) {
            return EndPlayReason.QUIT;
        }
        if (Sandboxes.isSandbox(level.dimension())) {
            return EndPlayReason.END_PLAY_IN_EDITOR;
        }
        return EndPlayReason.LEVEL_TRANSITION;
    }

    private static boolean quitting(Level level) {
        return level.isClientSide() ? clientQuitting : serverStopping;
    }

    // ---- watching an entity that carries no tree ----

    /**
     * Keeps an eye on {@code entity} for its end while somebody listens: an entity removed with its chunk is removed
     * without an event, and only a look every tick finds it. One that carries trees is looked at with them.
     */
    public static void watch(Entity entity) {
        if (!entity.isRemoved()) {
            ESLevelRuntime.watch(entity);
        }
    }

    /**
     * A player moved to another dimension is the same object, removed and put back: in play again, so its next end is
     * told too, and watched where it is now. Any other entity crosses as a new copy, which nobody listens to yet.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        BodyEvents events = Body.events(entity);
        if (events == null) {
            return;
        }
        events.endPlayTold = false;
        if (!events.endPlay.isEmpty() || !events.destroyed.isEmpty()) {
            ESLevelRuntime.watch(entity);
        }
    }

    // ---- the game ending ----

    /** Before the levels are made: preparing the spawn chunks already removes entities, which are not the last game's. */
    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        serverStopping = false;
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        serverStopping = true;
    }

    /** Client side: this client is leaving its world, or has joined one again. */
    public static void setClientQuitting(boolean quitting) {
        clientQuitting = quitting;
    }
}
