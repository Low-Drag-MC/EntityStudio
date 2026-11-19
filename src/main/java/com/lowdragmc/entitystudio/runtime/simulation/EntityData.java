package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.commands.data.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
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
     * {@code edits} made to the body in the sandbox the editor changes, as {@code /data} makes them — its UUID kept, a
     * player's refused — in a scene's edit level a step of its History. Where it is and which way it faces are moved as
     * the Game view's gizmo moves it: within reach, and by the mover that drives it (which would put it back otherwise);
     * and they, and its motion, cannot be taken out — {@code load} reads one gone as the world's origin. What it reads
     * into the attachments is sent on to the clients, as an attachment's own setter would, and so is what a frozen body
     * now wears.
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
        Map<EquipmentSlot, ItemStack> wore = equipment(entity);
        SceneEditing.entityChanging(sandbox, entityId);
        try {
            accessor.setData(after);
            if (moved) {
                Simulations.moveTo(entity, place.at(), place.yaw(), place.pitch());
            }
            syncAttachments(entity, before, after);
            sendEquipmentIfFrozen(entity, wore);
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

    /** What a living body wears, slot by slot; nothing for another. */
    private static Map<EquipmentSlot, ItemStack> equipment(Entity entity) {
        Map<EquipmentSlot, ItemStack> wears = new EnumMap<>(EquipmentSlot.class);
        if (entity instanceof LivingEntity living) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                wears.put(slot, living.getItemBySlot(slot).copy());
            }
        }
        return wears;
    }

    /**
     * The slots a frozen body's data changed sent to the clients watching it. A body sees its own equipment change on
     * its tick and sends it then ({@code LivingEntity.detectEquipmentUpdates}); a frozen one, a scene's edit level's,
     * gets no tick, and its clients would go on drawing what it wore.
     */
    private static void sendEquipmentIfFrozen(Entity entity, Map<EquipmentSlot, ItemStack> wore) {
        if (!(entity instanceof LivingEntity living)
                || !(living.level() instanceof ServerLevel level)
                || !level.tickRateManager().isEntityFrozen(living)) {
            return;
        }
        List<Pair<EquipmentSlot, ItemStack>> changed = new ArrayList<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack now = living.getItemBySlot(slot);
            if (!ItemStack.matches(wore.getOrDefault(slot, ItemStack.EMPTY), now)) {
                changed.add(Pair.of(slot, now.copy()));
            }
        }
        if (!changed.isEmpty()) {
            level.getChunkSource().broadcast(living, new ClientboundSetEquipmentPacket(living.getId(), changed));
        }
    }

    /** Each attachment whose save changed sent to the clients watching: {@code load} sets them without. */
    private static void syncAttachments(Entity entity, CompoundTag before, CompoundTag after) {
        CompoundTag was = before.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
        CompoundTag now = after.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
        Set<String> keys = new HashSet<>(was.getAllKeys());
        keys.addAll(now.getAllKeys());
        for (String key : keys) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            AttachmentType<?> type = id == null ? null : NeoForgeRegistries.ATTACHMENT_TYPES.get(id);
            // one not synced is not sent
            if (type != null && !Objects.equals(was.get(key), now.get(key))) {
                entity.syncData(type);
            }
        }
    }
}
