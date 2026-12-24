package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * A player's trip into a sandbox and back as they were (doc 63 §5.2, doc 65 §10.3). Their save is the snapshot, read
 * back before the move home, so the move itself resends the client everything that changed, as a trip to the Nether
 * does. Server thread only.
 */
public final class PlayerTrips {

    /**
     * The player being moved in or out, the only thing let through a sandbox's walls. Only them: anything another mod
     * moves along (a pet following the dimension change) would be lost with the sandbox.
     */
    @Nullable
    private static ServerPlayer moving;

    private PlayerTrips() {}

    public static boolean isMoving(Entity entity) {
        return moving != null && entity == moving;
    }

    /**
     * As {@code /tp} moves a player, out of a bed and off a mount too.
     *
     * @return whether they are now in {@code level}
     */
    public static boolean move(ServerPlayer player, ServerLevel level, Vec3 pos, float yRot, float xRot) {
        ServerPlayer outer = moving;
        moving = player;
        try {
            player.teleportTo(level, pos.x, pos.y, pos.z, Set.of(), yRot, xRot);
        } finally {
            moving = outer;
        }
        return player.level() == level;
    }

    /**
     * The death screen's respawn. {@code PlayerList.respawn} leaves pointing the connection at the new player to its
     * caller ({@code handleClientCommand}); left on the corpse, every later packet would move a player no longer in
     * the world.
     */
    public static ServerPlayer respawn(ServerPlayer player) {
        ServerPlayer reborn = player.server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
        reborn.connection.player = reborn;
        return reborn;
    }

    /**
     * Tells the client only when a container's screen is open: a close sent for the inventory closes whatever screen
     * the client shows, such as the editor watching the sandbox.
     */
    public static void closeMenus(ServerPlayer player) {
        if (player.containerMenu != player.inventoryMenu) {
            player.closeContainer();
        } else {
            player.doCloseContainer();
        }
    }

    /** Modifiers the save does not keep (equipment's, mostly), by attribute. */
    public static Map<ResourceLocation, List<ResourceLocation>> transientModifiers(ServerPlayer player) {
        Map<ResourceLocation, List<ResourceLocation>> out = new HashMap<>();
        ListTag saved = player.getAttributes().save();
        for (int i = 0; i < saved.size(); i++) {
            CompoundTag entry = saved.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(entry.getString("id"));
            AttributeInstance instance = id == null ? null : instance(player, id);
            if (instance == null) {
                continue;
            }
            Set<ResourceLocation> permanent = modifierIds(entry);
            List<ResourceLocation> others = new ArrayList<>();
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (!permanent.contains(modifier.id())) {
                    others.add(modifier.id());
                }
            }
            if (!others.isEmpty()) {
                out.put(id, others);
            }
        }
        return out;
    }

    /**
     * Reads a save back onto the player where they stand. {@code Entity.load} only overwrites what the save holds, so
     * what the trip added — effects, modifiers, tags, attachments, a worn prefab — comes off first.
     */
    public static void restore(
            ServerPlayer player, CompoundTag save, Map<ResourceLocation, List<ResourceLocation>> transientModifiers) {
        CompoundTag saved = save.copy();
        // load drops effects into the map without the callbacks that apply them; they go back through addEffect
        ListTag effects = saved.getList("active_effects", Tag.TAG_COMPOUND);
        saved.remove("active_effects");
        // where they stand: loaded as saved they would be set down at their home coordinates inside the sandbox; the
        // move home puts them there
        saved.put("Pos", doubles(player.getX(), player.getY(), player.getZ()));
        saved.put("Rotation", floats(player.getYRot(), player.getXRot()));
        saved.put("Motion", doubles(0, 0, 0));
        // the sandbox's grid, cursor and container would otherwise empty into the restored inventory on the way out
        closeMenus(player);
        // before load, so the trip's tree's teardown cannot undo what load puts back
        unmountNow(player);
        player.removeAllEffects();
        dropModifiersNotIn(player, saved.getList("attributes", Tag.TAG_COMPOUND), transientModifiers);
        dropAttachmentsNotIn(player, saved.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY));
        player.getTags().clear();
        if (!saved.contains("NeoForgeData")) {
            CompoundTag persistent = player.getPersistentData();
            for (String key : List.copyOf(persistent.getAllKeys())) {
                persistent.remove(key);
            }
        }
        player.setGameMode(GameType.byId(saved.getInt("playerGameType")));
        player.load(saved);
        // the previous mode too (F3+F4), which setGameMode just made the trip's
        player.loadGameTypes(saved);
        for (int i = 0; i < effects.size(); i++) {
            MobEffectInstance effect = MobEffectInstance.load(effects.getCompound(i));
            if (effect != null) {
                player.addEffect(effect);
            }
        }
        // load put the mounts back without telling anyone; setting them is what syncs them
        ESMounts mounts = player.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts != null) {
            player.setData(ESAttachments.MOUNTS, mounts);
        }
    }

    /** Everything off, and what its type gives forgotten with it: given again where it goes, not taken for taken off. */
    public static void unmountNow(ServerPlayer player) {
        player.removeData(ESAttachments.DEFAULT_MOUNTS_GIVEN);
        if (player.hasData(ESAttachments.MOUNTS)) {
            player.removeData(ESAttachments.MOUNTS);
            ESLevelRuntime.tick(player);
        }
    }

    /**
     * Takes off every modifier the save does not account for — {@code AttributeInstance.load} only adds the saved ones.
     * An attribute instance made during the trip gets its default base back.
     */
    private static void dropModifiersNotIn(
            ServerPlayer player, ListTag savedAttributes, Map<ResourceLocation, List<ResourceLocation>> transients) {
        Map<String, CompoundTag> before = new HashMap<>();
        for (int i = 0; i < savedAttributes.size(); i++) {
            before.put(savedAttributes.getCompound(i).getString("id"), savedAttributes.getCompound(i));
        }
        var defaults = DefaultAttributes.getSupplier(EntityType.PLAYER);
        ListTag now = player.getAttributes().save();
        for (int i = 0; i < now.size(); i++) {
            ResourceLocation id = ResourceLocation.tryParse(now.getCompound(i).getString("id"));
            var holder = id == null
                    ? null
                    : BuiltInRegistries.ATTRIBUTE.getHolder(id).orElse(null);
            AttributeInstance instance =
                    holder == null ? null : player.getAttributes().getInstance(holder);
            if (instance == null) {
                continue;
            }
            CompoundTag was = before.get(id.toString());
            Set<ResourceLocation> keep = was == null ? new HashSet<>() : modifierIds(was);
            keep.addAll(transients.getOrDefault(id, List.of()));
            for (AttributeModifier modifier : instance.getModifiers()) {
                if (!keep.contains(modifier.id())) {
                    instance.removeModifier(modifier.id());
                }
            }
            if (was == null && defaults.hasAttribute(holder)) {
                instance.setBaseValue(defaults.getBaseValue(holder));
            }
        }
    }

    private static Set<ResourceLocation> modifierIds(CompoundTag savedAttribute) {
        Set<ResourceLocation> ids = new HashSet<>();
        ListTag modifiers = savedAttribute.getList("modifiers", Tag.TAG_COMPOUND);
        for (int i = 0; i < modifiers.size(); i++) {
            AttributeModifier modifier = AttributeModifier.load(modifiers.getCompound(i));
            if (modifier != null) {
                ids.add(modifier.id());
            }
        }
        return ids;
    }

    @Nullable
    private static AttributeInstance instance(ServerPlayer player, ResourceLocation id) {
        return BuiltInRegistries.ATTRIBUTE
                .getHolder(id)
                .map(holder -> player.getAttributes().getInstance(holder))
                .orElse(null);
    }

    /** Every saved attachment the save does not have, but the trips' own: a trip still under way keeps its snapshot. */
    private static void dropAttachmentsNotIn(ServerPlayer player, CompoundTag saved) {
        CompoundTag now = player.serializeAttachments(player.registryAccess());
        if (now == null) {
            return;
        }
        for (String key : now.getAllKeys()) {
            if (saved.contains(key)) {
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(key);
            AttachmentType<?> type = id == null ? null : NeoForgeRegistries.ATTACHMENT_TYPES.get(id);
            if (type != null
                    && type != ESAttachments.SIMULATION.get()
                    && type != ESAttachments.SCENE_EDIT.get()
                    && type != ESAttachments.SCENE_PREVIEW.get()) {
                player.removeData(type);
            }
        }
    }

    private static ListTag doubles(double... values) {
        ListTag list = new ListTag();
        for (double value : values) {
            list.add(DoubleTag.valueOf(value));
        }
        return list;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float value : values) {
            list.add(FloatTag.valueOf(value));
        }
        return list;
    }
}
