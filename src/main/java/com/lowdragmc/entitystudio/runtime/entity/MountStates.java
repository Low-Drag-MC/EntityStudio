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
 * An entity's components' saved state, by mount (doc 65 §10.19): what their {@code SAVE} fields hold, written with the
 * same schema that replicates them ({@link ESStateSync#capture}). An attachment, so any entity wearing a prefab keeps it
 * — a pig, a player — and not only the two of ours.
 *
 * <p>Each mount's state read back goes on once, on the server, the first tick its tree is there and before that tick
 * runs it ({@code ESEntityTicker}): kept per mount, so a mount still without a tree (its prefab missing) holds back
 * only its own, saved as it was read till then — a body never ticked, in a frozen world or a chunk loaded but not
 * ticking, would otherwise save its prefab's defaults, or nothing. What then finds no component of its kind (the prefab
 * re-authored since) is dropped, not tried again: again would be every tick, putting back what the game changed since.
 *
 * <p>State is numbered by slot, the mount's components in order. So a mount put on another prefab or taken off, or
 * whose parts change — components or objects added or taken off for a scene — lets go of what was read for it, and a
 * tree made for another prefab, or other changes of it, than the mount's now is not saved from.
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
     * What {@code entity} read back put on the trees there are for it now. Server side, from its tick, before the trees
     * run: built the tick before, they have run once. Public for what drives a body's trees by hand, as a test does.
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
            if (mounts == null || mounts.find(mountId) == null) {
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
                // what was read had the body where it was saved, its mover's facing too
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
     * {@code entity} was put where it now is from outside — moved by the editor's tools, turned by a scene's placement.
     * While the state read back for it still waits for its trees, that state has it where it was saved: it is put here
     * again once its trees have it. Server side; not a player, whose client says where it is.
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
     * What {@code entity}'s trees hold kept as if read, their trees about to go while the body may still be saved or
     * copied: its level closing — a stopping server saves the entities still loaded once more after the level's trees
     * are gone — or a player taken out to be copied onto their respawn.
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
     * {@code entity} wears {@code now} under {@code mountId}, where it wore {@code was} — either null for none: what
     * was read for a mount taken off, put on another prefab or given other parts goes. Kept for another prefab, it would
     * be saved as that one's, and put into its components wherever their kinds line up. A mount put on where there was
     * none keeps what was read for its id.
     */
    static void remounted(Entity entity, String mountId, @Nullable ESMount was, @Nullable ESMount now) {
        if (was != null
                && (now == null
                        || !was.prefab().equals(now.prefab())
                        || !was.overrides().sameParts(now.overrides()))) {
            restructured(entity, mountId);
        }
    }

    /**
     * {@code mountId}'s parts changed on {@code entity} — components or objects added or taken off for a scene: what
     * was read for it is numbered by slots it no longer has, and goes.
     */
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
     * What the tree built for {@code mount} as it is now holds; null without one — none yet, or one made for other
     * changes of its prefab, whose slots may not be this one's.
     */
    @Nullable
    private static CompoundTag captured(@Nullable ESEntityRuntime handle, ESMount mount) {
        ESMount built = handle == null ? null : handle.builtFor(mount.id());
        List<ESComponent> slots = built == null || !built.buildsLike(mount) ? null : handle.slotsOf(mount.id());
        return slots == null ? null : ESStateSync.capture(slots);
    }
}
