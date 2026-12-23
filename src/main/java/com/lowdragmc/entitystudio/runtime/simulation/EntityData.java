package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.commands.data.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * A body's data as the editor's Inspector shows and changes it (doc 65 §10.12): its save as {@code /data} reads it,
 * minus the UUID, which a scene knows it by. Edits go into the save as it is now, a part at a time, never written back
 * whole: a simulated body changes every tick, and a copy read a second ago would undo that.
 */
public final class EntityData {

    /** Replaces what is at {@code path} (compound keys from the root) with {@code value}, or removes it when null. */
    public record Edit(List<String> path, @Nullable Tag value) {

        public Edit {
            path = List.copyOf(path);
            if (path.isEmpty()) {
                throw new IllegalArgumentException("an edit names a part");
            }
        }
    }

    public record Place(Vec3 at, float yaw, float pitch) {}

    private static final String POS = "Pos";
    private static final String ROTATION = "Rotation";
    private static final String MOTION = "Motion";

    private EntityData() {}

    /** Null unless {@code data} has a whole Pos and Rotation. */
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

    public static boolean moves(CompoundTag from, CompoundTag to) {
        return !Objects.equals(from.get(POS), to.get(POS)) || !Objects.equals(from.get(ROTATION), to.get(ROTATION));
    }

    /**
     * The edits that turn {@code from} into {@code to}: compounds both have are compared key by key, lists and other
     * values replaced whole.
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
     * Applies {@code edits} to {@code data} in place. A set makes the compounds missing on its path; removing a part
     * that is not there is a no-op.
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

    public static CompoundTag read(Entity entity) {
        CompoundTag data = new EntityDataAccessor(entity).getData();
        data.remove(Entity.UUID_TAG);
        return data;
    }

    /**
     * Sets an object's name and tags as a name tag and {@code /tag} do (doc 65 §10.20), not through its data:
     * {@code load} keeps a name or tag the data does not mention. In a scene, one History step.
     *
     * @param name blank for none; null to leave it
     * @param tags all it is to have; null to leave them
     * @return empty when done, else why not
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
     * Applies {@code edits} to a body in the edited sandbox as {@code /data} would, keeping its UUID and refusing
     * players; in a scene's edit level, one History step. A move goes as the Game view's gizmo moves it: within reach,
     * and through its mover, which would put it back otherwise. Pos, Rotation and Motion cannot be removed:
     * {@code load} reads a missing one as the world origin. The body is then resent to clients ({@link #sendAgain}).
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
            // it may have taken part of it: restore the old data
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
     * Puts {@code entity}, and what rode it, back as {@code save} has them: its trees dropped, nothing of them kept,
     * what it was given since taken off, its data loaded over, and on it who rode it then. The same body; its clients
     * are to be sent it again ({@link #sendAgain}).
     *
     * @param save as {@code SceneObjects.save} makes it, of one riding nothing
     */
    public static void putBack(ServerLevel level, Entity entity, CompoundTag save) {
        entity.stopRiding();
        putBackWithRiders(level, entity, save);
    }

    private static void putBackWithRiders(ServerLevel level, Entity entity, CompoundTag save) {
        ESLevelRuntime.dropTrees(entity);
        takeOffSince(entity, save);
        try {
            new EntityDataAccessor(entity).setData(save);
        } catch (CommandSyntaxException e) {
            throw new IllegalStateException(e); // a player's, which nobody saves
        }
        Map<Entity, CompoundTag> rode = new LinkedHashMap<>();
        for (Tag each : save.getList(Entity.PASSENGERS_TAG, Tag.TAG_COMPOUND)) {
            CompoundTag rider = (CompoundTag) each;
            Entity there = rider.hasUUID(Entity.UUID_TAG) ? level.getEntity(rider.getUUID(Entity.UUID_TAG)) : null;
            if (there != null && !there.isRemoved()) {
                rode.put(there, rider);
            }
        }
        for (Entity on : List.copyOf(entity.getPassengers())) {
            // a player is in no save, and stays on
            if (!rode.containsKey(on) && !(on instanceof Player)) {
                on.stopRiding();
            }
        }
        rode.forEach((rider, its) -> {
            putBackWithRiders(level, rider, its);
            if (rider.getVehicle() != entity) {
                rider.startRiding(entity, true);
            }
        });
    }

    /** Takes off what {@code entity} has and {@code save} does not name, which a load of it would leave as it is. */
    private static void takeOffSince(Entity entity, CompoundTag save) {
        CompoundTag now = new EntityDataAccessor(entity).getData();
        CompoundTag had = save.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
        for (String key : now.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY).getAllKeys()) {
            AttachmentType<?> given =
                    had.contains(key) ? null : NeoForgeRegistries.ATTACHMENT_TYPES.get(ResourceLocation.parse(key));
            if (given != null) {
                entity.removeData(given);
            }
        }
        if (!save.contains("CustomName")) {
            entity.setCustomName(null);
        }
        if (!save.contains("Tags")) {
            entity.getTags().clear();
        }
        if (!(entity instanceof LivingEntity living)) {
            return;
        }
        // all of them, as a load only adds
        living.removeAllEffects();
        if (living.isSleeping() && !save.contains("SleepingX")) {
            living.stopSleeping();
        }
        // an attribute only read is in the save from then on: it stays, at what the body's type has it
        for (Tag each : now.getList("attributes", Tag.TAG_COMPOUND)) {
            CompoundTag attribute = (CompoundTag) each;
            AttributeInstance held = BuiltInRegistries.ATTRIBUTE
                    .getHolder(ResourceLocation.parse(attribute.getString("id")))
                    .map(living::getAttribute)
                    .orElse(null);
            if (held != null) {
                // those a save has, not what its equipment gives it, which is given only as that changes
                for (Tag modifier : attribute.getList("modifiers", Tag.TAG_COMPOUND)) {
                    held.removeModifier(ResourceLocation.parse(((CompoundTag) modifier).getString("id")));
                }
                held.setBaseValue(typesOwn(living).getBaseValue(held.getAttribute()));
            }
        }
    }

    @SuppressWarnings("unchecked") // a living body's type is one of a living body
    private static AttributeSupplier typesOwn(LivingEntity living) {
        return DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) living.getType());
    }

    /**
     * Sets the overrides of {@code entityId}'s mount {@code mountId} (doc 65 §10.18, §10.19). Only in the edit level of
     * the scene the player edits, as a History step: a running world's trees are played, not authored. Sent to watching
     * clients like any mount change; the asking client already has the tree they describe.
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
        // not a scene object: what a player wears goes with them, not into the scene's file or History
        if (entity instanceof Player) {
            return Optional.of(Component.translatable("es.simulation.data.player"));
        }
        ESMount mount = IESEntity.of(entity).esMount(mountId);
        if (mount == null) {
            return Optional.of(Component.translatable("es.scene.overrides.no_mount"));
        }
        // a new revision alone is still echoed to the client that set it (MountOverrides#revision)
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
     * Resends {@code entity} to watching clients as if it came into view (doc 65 §10.16), so each client's copy is
     * rebuilt from everything a client is ever sent, for any mod's entity. Its ticks would send only part of what
     * {@code load} changed (no attachments, nothing sent only on spawn), and nothing while frozen.
     */
    public static void sendAgain(ServerLevel level, Entity entity) {
        level.getChunkSource().removeEntity(entity);
        level.getChunkSource().addEntity(entity);
    }
}
