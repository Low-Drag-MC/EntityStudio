package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import org.jetbrains.annotations.Nullable;

/**
 * The saved state of an entity's components, by mount (doc 65 §10.19): their {@code SAVE} fields, in the schema that
 * replicates them ({@link ESStateSync#capture}). An attachment, so any entity wearing a prefab keeps it, not only ours.
 *
 * <p>What was read is applied once per mount, on the server, the first tick that finds its tree in play, before the tree
 * runs ({@code ESEntityTicker}). Until then it is saved back as read: a body never ticked (a frozen world, a chunk loaded
 * but not ticking), whose tree only stands by, would otherwise save its prefab's defaults. Kept per mount, so a mount with no tree yet (its
 * prefab missing) holds back only its own. State that finds no component of its kind (the prefab re-authored) is
 * dropped, not retried: that would be every tick, undoing what the game changed since.
 *
 * <p>State is numbered by slot, the mount's components in order. So a mount taken off, put on another prefab or given
 * other parts drops what was read for it, and a tree built for another prefab or other overrides than the mount's now
 * is not saved from.
 */
public final class MountStates {

    static final IAttachmentSerializer<CompoundTag, MountStates> SERIALIZER = new IAttachmentSerializer<>() {
        @Override
        public MountStates read(IAttachmentHolder holder, CompoundTag tag, HolderLookup.Provider provider) {
            MountStates states = new MountStates(holder);
            states.pending = tag.copy();
            return states;
        }

        @Nullable
        @Override
        public CompoundTag write(MountStates states, HolderLookup.Provider provider) {
            CompoundTag tag = states.write();
            return tag.isEmpty() ? null : tag;
        }
    };

    @Nullable
    private final Entity entity;

    /** What was read, by mount id, each until that mount's tree has it. */
    private CompoundTag pending = new CompoundTag();

    MountStates(IAttachmentHolder holder) {
        this.entity = holder instanceof Entity body ? body : null;
    }

    /**
     * Applies what was read to the trees {@code entity} has now. Server side, from its tick, before the trees run
     * (built the tick before, they have already run once). Public for code that drives a body's trees by hand, as a
     * test does.
     */
    public static void applyPending(Entity entity) {
        MountStates states = entity.getExistingDataOrNull(ESAttachments.STATE);
        if (states != null && !states.pending.isEmpty()) {
            states.apply();
        }
    }

    private void apply() {
        ESEntityRuntime handle = entity == null ? null : ESEntityRuntime.of(entity);
        if (handle == null) {
            return;
        }
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        boolean restored = false;
        for (String mountId : List.copyOf(pending.getAllKeys())) {
            if (mounts == null || !mounts.builds(mountId)) {
                pending.remove(mountId);
                continue;
            }
            List<ESComponent> slots = handle.slotsOf(mountId);
            if (slots != null) {
                ESStateSync.restore(slots, pending.getCompound(mountId));
                pending.remove(mountId);
                restored = true;
            }
        }
        Placed placed = entity.getExistingDataOrNull(ESAttachments.PLACED);
        if (placed != null) {
            if (restored) {
                // the restored mover has the body where it was saved, facing too: put it back where it was placed
                MovementComponent mover = ESEntityRuntime.drivingMover(entity);
                if (mover != null) {
                    mover.placeNow(placed.x(), placed.y(), placed.z(), placed.yaw(), placed.pitch());
                }
            }
            if (pending.isEmpty()) {
                entity.removeData(ESAttachments.PLACED);
            }
        }
    }

    /**
     * Whether one of {@code trees} is still on its prefab's values, what was read for it coming with its next tick. Not
     * asked by a mount with no tree, whose state may wait for good.
     */
    public static boolean isOwedTo(Entity entity, ESEntityRuntime trees) {
        MountStates states = entity.getExistingDataOrNull(ESAttachments.STATE);
        if (states != null && !states.pending.isEmpty()) {
            for (String mountId : states.pending.getAllKeys()) {
                if (trees.instance(mountId) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Gives what was read to {@code trees}, built aside for a body in no level ({@code ESLevelRuntime.readAside}). */
    static void applyAside(Entity entity, ESEntityRuntime trees) {
        MountStates states = entity.getExistingDataOrNull(ESAttachments.STATE);
        if (states == null) {
            return;
        }
        for (String mountId : states.pending.getAllKeys()) {
            List<ESComponent> slots = trees.slotsStandingBy(mountId);
            if (slots != null) {
                ESStateSync.restore(slots, states.pending.getCompound(mountId));
            }
        }
    }

    /**
     * {@code entity} was just moved from outside (the editor's tools, a scene's placement). While its read state still
     * waits for its trees, that state would put it back where it was saved, so it is put here again once applied.
     * Server side; never a player, whose client says where it is.
     */
    public static void placedFromOutside(Entity entity) {
        MountStates states = entity.getExistingDataOrNull(ESAttachments.STATE);
        if (states != null
                && !states.pending.isEmpty()
                && !entity.level().isClientSide
                && !(entity instanceof Player)) {
            entity.setData(
                    ESAttachments.PLACED,
                    new Placed(entity.getX(), entity.getY(), entity.getZ(), entity.getYRot(), entity.getXRot()));
        }
    }

    /** Where a body was put from outside ({@link #placedFromOutside}). */
    public record Placed(double x, double y, double z, float yaw, float pitch) {

        public static final Placed ORIGIN = new Placed(0, 0, 0, 0, 0);

        public static final Codec<Placed> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.DOUBLE.fieldOf("x").forGetter(Placed::x),
                        Codec.DOUBLE.fieldOf("y").forGetter(Placed::y),
                        Codec.DOUBLE.fieldOf("z").forGetter(Placed::z),
                        Codec.FLOAT.fieldOf("yaw").forGetter(Placed::yaw),
                        Codec.FLOAT.fieldOf("pitch").forGetter(Placed::pitch))
                .apply(instance, Placed::new));
    }

    /**
     * Keeps what {@code entity}'s trees hold as if read, for trees about to go while the body may still be saved or
     * copied: its level closing (a stopping server saves loaded entities once more after the trees are gone), or a
     * player removed to be copied onto their respawn.
     */
    static void holdAsTheyAre(Entity entity, ESEntityRuntime handle) {
        MountStates states = entity.getExistingDataOrNull(ESAttachments.STATE);
        ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (states == null || mounts == null) {
            return;
        }
        for (ESMount mount : mounts.mounts()) {
            if (!states.pending.contains(mount.id(), Tag.TAG_COMPOUND)) {
                CompoundTag state = captured(handle, mount);
                if (state != null && !state.isEmpty()) {
                    states.pending.put(mount.id(), state);
                }
            }
        }
    }

    /**
     * {@code mountId} went from {@code was} to {@code now}, either null for none. What was read is dropped for a mount
     * taken off, put on another prefab or given other parts: kept, it would be saved as the new prefab's and restored
     * into whichever components line up by kind. A mount put on where there was none keeps what was read for its id.
     */
    static void remounted(Entity entity, String mountId, @Nullable ESMount was, @Nullable ESMount now) {
        if (was != null
                && (now == null
                        || !was.prefab().equals(now.prefab())
                        || !was.overrides().sameParts(now.overrides()))) {
            restructured(entity, mountId);
        }
    }

    /** {@code mountId}'s parts changed, so what was read for it, numbered by slots it no longer has, is dropped. */
    static void restructured(Entity entity, String mountId) {
        MountStates states = entity.getExistingDataOrNull(ESAttachments.STATE);
        if (states != null) {
            states.pending.remove(mountId);
            if (states.pending.isEmpty()) {
                entity.removeData(ESAttachments.PLACED);
            }
        }
    }

    /** The components' state, by mount; for a mount whose tree does not have what was read yet, that instead. */
    private CompoundTag write() {
        CompoundTag saved = new CompoundTag();
        ESMounts mounts = entity == null ? null : entity.getExistingDataOrNull(ESAttachments.MOUNTS);
        if (mounts == null) {
            return saved;
        }
        ESEntityRuntime handle = ESEntityRuntime.of(entity);
        for (ESMount mount : mounts.mounts()) {
            CompoundTag state = pending.contains(mount.id(), Tag.TAG_COMPOUND)
                    ? pending.getCompound(mount.id()).copy()
                    : captured(handle, mount);
            if (state != null && !state.isEmpty()) {
                saved.put(mount.id(), state);
            }
        }
        return saved;
    }

    /**
     * The state of the tree built for {@code mount} as it is now; null when there is none yet, or it was built for
     * other overrides, whose slots may differ.
     */
    @Nullable
    private static CompoundTag captured(@Nullable ESEntityRuntime handle, ESMount mount) {
        ESMount built = handle == null ? null : handle.builtFor(mount.id());
        List<ESComponent> slots = built == null || !built.buildsLike(mount) ? null : handle.slotsOf(mount.id());
        return slots == null ? null : ESStateSync.capture(slots);
    }
}
