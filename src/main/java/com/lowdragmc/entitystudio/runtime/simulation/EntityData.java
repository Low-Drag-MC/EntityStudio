package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.data.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A body's data as the editor's Inspector shows it and changes it (doc 65 §10.12): its save as {@code /data} reads it,
 * without its UUID — what a scene knows it by, and what {@code /data} never changes either. Changed a part at a time: the
 * parts an edit names go into the save as the body has it now, the rest stays — a simulation's body changes every tick,
 * and a copy read a second ago written back whole would undo that.
 */
public final class EntityData {

    /** What is at {@code path} — keys of compounds, from the top — replaced by {@code value}, or taken out with none. */
    public record Edit(List<String> path, @Nullable Tag value) {

        public Edit {
            path = List.copyOf(path);
            if (path.isEmpty()) {
                throw new IllegalArgumentException("an edit names a part");
            }
        }
    }

    /** Where a body's data puts it, and which way it has it face. */
    public record Place(Vec3 at, float yaw, float pitch) {}

    private static final String POS = "Pos";
    private static final String ROTATION = "Rotation";
    private static final String MOTION = "Motion";

    private EntityData() {}

    /** Where {@code data} puts a body; null for data without a whole Pos and Rotation. */
    @Nullable
    public static Place place(CompoundTag data) {
        ListTag pos = data.getList(POS, Tag.TAG_DOUBLE);
        ListTag rotation = data.getList(ROTATION, Tag.TAG_FLOAT);
        if (pos.size() != 3 || rotation.size() != 2) {
            return null;
        }
        return new Place(
                new Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)),
                rotation.getFloat(0),
                rotation.getFloat(1));
    }

    /** Whether {@code to} puts a body somewhere else than {@code from} does, or turns it. */
    public static boolean moves(CompoundTag from, CompoundTag to) {
        return !Objects.equals(from.get(POS), to.get(POS)) || !Objects.equals(from.get(ROTATION), to.get(ROTATION));
    }

    /**
     * What turns {@code from} into {@code to}: a part replaced, or taken out, per difference — inside a compound both have,
     * its own parts; a list or any other value whole.
     */
    public static List<Edit> diff(CompoundTag from, CompoundTag to) {
        List<Edit> edits = new ArrayList<>();
        diff(List.of(), from, to, edits);
        return edits;
    }

    private static void diff(List<String> at, CompoundTag from, CompoundTag to, List<Edit> edits) {
        for (String key : from.getAllKeys()) {
            if (!to.contains(key)) {
                edits.add(new Edit(path(at, key), null));
            }
        }
        for (String key : to.getAllKeys()) {
            Tag was = from.get(key);
            Tag now = to.get(key);
            if (was instanceof CompoundTag a && now instanceof CompoundTag b) {
                diff(path(at, key), a, b, edits);
            } else if (now != null && !Objects.equals(was, now)) {
                edits.add(new Edit(path(at, key), now.copy()));
            }
        }
    }

    private static List<String> path(List<String> at, String key) {
        List<String> path = new ArrayList<>(at);
        path.add(key);
        return path;
    }

    /**
     * {@code edits} made to {@code data}, in place: a part set goes in, the compounds on its way made where they are
     * missing; a part taken out that is not there any more is nothing to do.
     */
    public static void apply(CompoundTag data, List<Edit> edits) {
        for (Edit edit : edits) {
            CompoundTag in = data;
            List<String> path = edit.path();
            for (int i = 0; i < path.size() - 1 && in != null; i++) {
                Tag child = in.get(path.get(i));
                if (child instanceof CompoundTag compound) {
                    in = compound;
                } else if (edit.value() == null) {
                    in = null;
                } else {
                    CompoundTag made = new CompoundTag();
                    in.put(path.get(i), made);
                    in = made;
                }
            }
            if (in == null) {
                continue;
            }
            if (edit.value() == null) {
                in.remove(path.getLast());
            } else {
                in.put(path.getLast(), edit.value().copy());
            }
        }
    }

    /** The body's data as the Inspector shows it: its save, its UUID left out. */
    public static CompoundTag read(Entity entity) {
        CompoundTag data = new EntityDataAccessor(entity).getData();
        data.remove(Entity.UUID_TAG);
        return data;
    }

    /**
     * An object's own name and its tags given as a name tag and the {@code /tag} command give them (doc 65 §10.20) — not
     * as data read in, which leaves on a body the name and tags it does not mention. In a scene, one step of its History.
     *
     * @param name blank for none; null to leave it
     * @param tags all it is to have; null to leave them
     * @return empty when given, else why not
     */
    public static Optional<Component> nameAndTags(
            ServerPlayer player, int entityId, @Nullable String name, @Nullable List<String> tags) {
        SandboxLevel sandbox = SimulationNetwork.editedSandbox(player);
        Entity entity = sandbox == null ? null : sandbox.getEntity(entityId);
        if (entity == null || entity.isRemoved()) {
            return Optional.of(Component.translatable("es.simulation.data.gone"));
        }
        if (entity instanceof Player) {
            return Optional.of(Component.translatable("es.simulation.data.player"));
        }
        SceneEditing.entityChanging(sandbox, entityId);
        if (name != null) {
            entity.setCustomName(name.isBlank() ? null : Component.literal(name.strip()));
        }
        if (tags != null) {
            List.copyOf(entity.getTags()).forEach(entity::removeTag);
            tags.forEach(entity::addTag);
        }
        return Optional.empty();
    }

    /**
     * {@code edits} made to the body in the sandbox the editor changes, as {@code /data} makes them — its UUID kept, a
     * player's refused — in a scene's edit level a step of its History. Where it is and which way it faces are moved as
     * the Game view's gizmo moves it: within reach, and by the mover that drives it (which would put it back otherwise);
     * and they, and its motion, cannot be taken out — {@code load} reads one gone as the world's origin. Then sent again
     * to the clients that see it ({@link #sendAgain}).
     *
     * @return empty when done; why not otherwise, the body left as it was
     */
    public static Optional<Component> edit(ServerPlayer player, int entityId, List<Edit> edits) {
        SandboxLevel sandbox = SimulationNetwork.editedSandbox(player);
        Entity entity = sandbox == null ? null : sandbox.getEntity(entityId);
        if (entity == null || entity.isRemoved()) {
            return Optional.of(Component.translatable("es.simulation.data.gone"));
        }
        if (entity instanceof Player) {
            return Optional.of(Component.translatable("es.simulation.data.player"));
        }
        EntityDataAccessor accessor = new EntityDataAccessor(entity);
        CompoundTag before = accessor.getData();
        CompoundTag after = before.copy();
        apply(after, edits);
        if (after.equals(before)) {
            return Optional.empty();
        }
        Place place = place(after);
        if (place == null || after.getList(MOTION, Tag.TAG_DOUBLE).size() != 3) {
            return Optional.of(Component.translatable("es.simulation.data.needed"));
        }
        boolean moved = moves(before, after);
        if (moved && place.at().distanceTo(player.position()) > SimulationNetwork.REACH) {
            return Optional.of(
                    Component.translatable("es.simulation.data.far", Integer.toString((int) SimulationNetwork.REACH)));
        }
        SceneEditing.entityChanging(sandbox, entityId);
        try {
            accessor.setData(after);
            if (moved) {
                Simulations.moveTo(entity, place.at(), place.yaw(), place.pitch());
            }
            sendAgain(sandbox, entity);
            return Optional.empty();
        } catch (CommandSyntaxException | RuntimeException e) {
            EntityStudio.LOGGER.warn("[es] an entity would not take the data the Inspector gave it", e);
            // part taken, maybe: what it was put back
            try {
                accessor.setData(before);
            } catch (CommandSyntaxException | RuntimeException again) {
                EntityStudio.LOGGER.error("[es] and would not take its own data back", again);
            }
            return Optional.of(Component.translatable(
                    "es.simulation.data.refused", Objects.requireNonNullElse(e.getMessage(), e.toString())));
        }
    }

    /**
     * What {@code entityId}'s mount {@code mountId} changes of its prefab, set to {@code overrides} — a prefab in a
     * scene given values, components and objects of its own (doc 65 §10.18, §10.19). In the edit level of the scene the
     * player edits alone, as a step of its History: a running world's trees are played, not authored. Sent to the
     * clients that see it as any change of a mount is; the one that asked has its tree as they say already.
     *
     * @param stepKey what the step is called in the History, of {@code stepArg}; null to call it by the body's name
     * @return empty when done; why not otherwise, the body left as it was
     */
    public static Optional<Component> setOverrides(
            ServerPlayer player,
            int entityId,
            String mountId,
            MountOverrides overrides,
            @Nullable String stepKey,
            String stepArg) {
        SandboxLevel level = SimulationNetwork.mayUse(player) ? SceneEditing.editLevel(player) : null;
        if (level == null) {
            return Optional.of(Component.translatable("es.scene.overrides.not_editing"));
        }
        Entity entity = level.getEntity(entityId);
        if (entity == null || entity.isRemoved()) {
            return Optional.of(Component.translatable("es.simulation.data.gone"));
        }
        // no object of the scene: what a player wears goes with them, not into its file or History
        if (entity instanceof Player) {
            return Optional.of(Component.translatable("es.simulation.data.player"));
        }
        ESMount mount = IESEntity.of(entity).esMount(mountId);
        if (mount == null) {
            return Optional.of(Component.translatable("es.scene.overrides.no_mount"));
        }
        // the revision too, said back to the client that set it ({@link MountOverrides#revision})
        if (!mount.overrides().equals(overrides) || mount.overrides().revision() != overrides.revision()) {
            SceneEditing.entityChanging(level, entityId);
            if (stepKey != null && !mount.overrides().equals(overrides)) {
                SceneEditing.label(level, stepKey, stepArg);
            }
            IESEntity.of(entity).updateESMount(mount.withOverrides(overrides));
        }
        return Optional.empty();
    }

    /**
     * {@code entity} sent again to the clients that see it, as it is when it comes into their view (doc 65 §10.16): the
     * client's copy made afresh from what the server sends then, which is all it is ever made of — for any body of any
     * mod, every part a client is sent. Its ticks send only some of what {@code load} changed (no attachment it read,
     * nothing sent only as it comes into view), and frozen they send nothing: a client's copy does not tick to where it
     * was sent either.
     */
    private static void sendAgain(ServerLevel level, Entity entity) {
        level.getChunkSource().removeEntity(entity);
        level.getChunkSource().addEntity(entity);
    }
}
