package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.simulation.EntityData;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationNetwork;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The single-player server, which runs in this process on a thread of its own (doc 63 §11.18): the Inspector's server
 * view shows its objects themselves, as Unreal's editor shows a play session's server world, and writes to them on its
 * thread, between two of its ticks.
 */
public final class ServerSide {

    /** Never waited on for good: the server may itself be waiting on this thread, or stalled on a save. */
    private static final long WAIT_MS = 1000;

    private static final int WAITING = 0;
    private static final int STARTED = 1;
    private static final int ABANDONED = 2;

    /** An object of the server's world, with its components as they were read there; {@link #MISSING} for none. */
    public record Found(@Nullable ESObject object, List<ESComponent> components) {

        public static final Found MISSING = new Found(null, List.of());
    }

    private ServerSide() {}

    /**
     * The object in the player's own sandbox — {@link Found#MISSING} when there is none, or they are not simulating there;
     * null when the server did not answer in time, which says nothing about the object.
     */
    @Nullable
    public static Found find(ObjectAddress address) {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return Found.MISSING;
        }
        UUID self = player.getUUID();
        try {
            return server.submit(() -> {
                        ServerPlayer owner = server.getPlayerList().getPlayer(self);
                        SandboxLevel sandbox = owner == null ? null : Simulations.ownSandbox(owner);
                        ESObject object = sandbox == null ? null : address.resolve(sandbox);
                        return object == null ? Found.MISSING : new Found(object, List.copyOf(object.components()));
                    })
                    .get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (ExecutionException e) {
            EntityStudio.LOGGER.warn("[es] looking an object up on the server failed", e.getCause());
            return Found.MISSING;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * The server's copy of a body in the sandbox the editor changes — the player's own simulation's, or the scene's edit
     * level they stand in; {@link Optional#empty()} when there is none; null when the server did not answer in time.
     */
    @Nullable
    public static Optional<Entity> findEntity(int id) {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return Optional.empty();
        }
        UUID self = player.getUUID();
        try {
            return server.submit(() -> {
                        ServerPlayer owner = server.getPlayerList().getPlayer(self);
                        SandboxLevel sandbox = owner == null ? null : SimulationNetwork.editedSandbox(owner);
                        return Optional.ofNullable(sandbox == null ? null : sandbox.getEntity(id));
                    })
                    .get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (ExecutionException e) {
            EntityStudio.LOGGER.warn("[es] looking a body up on the server failed", e.getCause());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * A body's data as the server has it ({@link EntityData#read}), handed to {@code then} on this thread once the server
     * got to it: empty for none in the sandbox the editor changes, or a player's. Not waited for: read over and over
     * while it is shown, and a busy server would stall the editor each time.
     */
    public static void readData(int id, Consumer<Optional<CompoundTag>> then) {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            then.accept(Optional.empty());
            return;
        }
        UUID self = player.getUUID();
        server.submit(() -> {
                    ServerPlayer owner = server.getPlayerList().getPlayer(self);
                    SandboxLevel sandbox = owner == null ? null : SimulationNetwork.editedSandbox(owner);
                    Entity entity = sandbox == null ? null : sandbox.getEntity(id);
                    return entity == null || entity instanceof Player
                            ? Optional.<CompoundTag>empty()
                            : Optional.of(EntityData.read(entity));
                })
                .whenCompleteAsync(
                        (data, failed) -> {
                            if (failed != null) {
                                EntityStudio.LOGGER.warn("[es] reading a body's data on the server failed", failed);
                            }
                            then.accept(failed == null ? data : Optional.empty());
                        },
                        Minecraft.getInstance());
    }

    /**
     * A scene object's own name and tags given on the server's thread ({@link EntityData#nameAndTags}), its answer
     * handed to {@code then} on this one: empty when given, why not otherwise.
     */
    public static void nameAndTags(
            int id, @Nullable String name, @Nullable List<String> tags, Consumer<Optional<Component>> then) {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return;
        }
        UUID self = player.getUUID();
        server.submit(() -> {
                    ServerPlayer owner = server.getPlayerList().getPlayer(self);
                    return owner == null
                            ? Optional.of((Component) Component.translatable("es.simulation.data.gone"))
                            : EntityData.nameAndTags(owner, id, name, tags);
                })
                .whenCompleteAsync(
                        (refused, failed) -> then.accept(
                                failed == null
                                        ? refused
                                        : Optional.of(Component.translatable("es.scene.refused.failed"))),
                        Minecraft.getInstance());
    }

    /**
     * {@code edits} made to a body's data on the server's thread ({@link EntityData#edit}), its answer handed to
     * {@code then} on this one: empty when made, why not otherwise.
     */
    public static void editData(int id, List<EntityData.Edit> edits, Consumer<Optional<Component>> then) {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return;
        }
        UUID self = player.getUUID();
        server.submit(() -> {
                    ServerPlayer owner = server.getPlayerList().getPlayer(self);
                    return owner == null
                            ? Optional.of((Component) Component.translatable("es.simulation.data.gone"))
                            : EntityData.edit(owner, id, edits);
                })
                .whenCompleteAsync(
                        (refused, failed) -> {
                            if (failed != null) {
                                EntityStudio.LOGGER.warn("[es] changing a body's data on the server failed", failed);
                            }
                            then.accept(
                                    failed == null
                                            ? refused
                                            : Optional.of(Component.translatable("es.scene.refused.failed")));
                        },
                        Minecraft.getInstance());
    }

    /**
     * What a body's mount changes of its prefab set on the server's thread ({@link EntityData#setOverrides}), its answer
     * handed to {@code then} on this one: empty when made, why not otherwise.
     *
     * @param stepKey what the step of the scene's History is called, of {@code stepArg}; null for a value's own name
     */
    public static void setOverrides(
            int id,
            String mountId,
            MountOverrides overrides,
            @Nullable String stepKey,
            String stepArg,
            Consumer<Optional<Component>> then) {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return;
        }
        UUID self = player.getUUID();
        server.submit(() -> {
                    ServerPlayer owner = server.getPlayerList().getPlayer(self);
                    return owner == null
                            ? Optional.of((Component) Component.translatable("es.simulation.data.gone"))
                            : EntityData.setOverrides(owner, id, mountId, overrides, stepKey, stepArg);
                })
                .whenCompleteAsync(
                        (refused, failed) -> {
                            if (failed != null) {
                                EntityStudio.LOGGER.warn(
                                        "[es] changing a prefab's values on the server failed", failed);
                            }
                            then.accept(
                                    failed == null
                                            ? refused
                                            : Optional.of(Component.translatable("es.scene.refused.failed")));
                        },
                        Minecraft.getInstance());
    }

    /**
     * The player's own simulation, the server's objects — empty when they are not simulating in their own sandbox; null
     * when the server did not answer in time.
     */
    @Nullable
    public static Optional<SimulationSettings.Context> ownSimulation() {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return Optional.empty();
        }
        UUID self = player.getUUID();
        try {
            return server.submit(() -> {
                        ServerPlayer owner = server.getPlayerList().getPlayer(self);
                        SandboxLevel sandbox = owner == null ? null : Simulations.ownSandbox(owner);
                        return sandbox == null
                                ? Optional.<SimulationSettings.Context>empty()
                                : Optional.of(new SimulationSettings.Context(owner, sandbox));
                    })
                    .get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (ExecutionException e) {
            EntityStudio.LOGGER.warn("[es] looking the simulation up on the server failed", e.getCause());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * A body put somewhere, on the server's thread and waited for: the server's copy is there when this returns, as a
     * row reading it back expects. Taken as the Game view's gizmo is ({@link SimulationNetwork#apply}): in the sandbox
     * the editor changes, the player themselves too but never another, and in a scene's edit level a step.
     */
    public static void moveBody(int id, Vec3 at, float yaw, float pitch) {
        var player = Minecraft.getInstance().player;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (player == null || server == null) {
            return;
        }
        UUID self = player.getUUID();
        writes(null).execute(() -> {
            ServerPlayer owner = server.getPlayerList().getPlayer(self);
            if (owner != null) {
                SimulationNetwork.apply(owner, SimulationPayloads.Change.move(id, at, yaw, pitch));
            }
        });
    }

    /**
     * {@code read} made on the server's thread — what touches more of its objects than their fields: their matrices are
     * worked out in place, and the server's own tick may be doing the same. Null when the server did not answer within
     * {@code waitMs}.
     */
    @Nullable
    public static <T> T read(Supplier<T> read, long waitMs) {
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) {
            return null;
        }
        if (server.isSameThread()) {
            return read.get();
        }
        try {
            return server.submit(read).get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (ExecutionException e) {
            EntityStudio.LOGGER.warn("[es] reading from the server failed", e.getCause());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * What rows editing the server's objects write through: on its thread, a component told its state changed for its
     * clients, and a refresh the edit asked for asked again here.
     */
    public static Executor writes(@Nullable ESComponent component) {
        return write -> {
            boolean[] refresh = {false};
            runWhileWaited(() -> refresh[0] = InspectorRefresh.collecting(() -> {
                write.run();
                if (component != null) {
                    component.markStateDirty();
                }
            }));
            if (refresh[0]) {
                InspectorRefresh.request();
            }
        };
    }

    /**
     * On the server's thread while this one waits for it, or not at all: a write's row may touch the screen, and one
     * the server only got to after this thread had given up would do so with the screen moving on.
     */
    private static void runWhileWaited(Runnable task) {
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) {
            return;
        }
        if (server.isSameThread()) {
            task.run();
            return;
        }
        AtomicInteger state = new AtomicInteger(WAITING);
        CompletableFuture<Void> done = server.submit(() -> {
            if (state.compareAndSet(WAITING, STARTED)) {
                task.run();
            }
        });
        try {
            done.get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            if (state.compareAndSet(WAITING, ABANDONED)) {
                EntityStudio.LOGGER.warn(
                        "[es] the server did not get to an edit from the editor within {} ms; " + "it was not made",
                        WAIT_MS);
                return;
            }
            try {
                done.join();
            } catch (CompletionException failed) {
                EntityStudio.LOGGER.warn("[es] an edit from the editor failed on the server", failed.getCause());
            }
        } catch (ExecutionException e) {
            EntityStudio.LOGGER.warn("[es] an edit from the editor failed on the server", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
