package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePreviews;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

/**
 * An edit level's changes as the editor's history steps (doc 65 §10.4, §10.8): every block about to change, and every
 * object put down, taken out or about to be changed, is noted as it was, and a tick's changes (one placement, one
 * break, a command's whole fill) are one step. The editor's Undo and Redo name a step by id. The scene's objects are
 * kept up to date with it.
 *
 * <p>Only block changes a chunk's {@code setBlockState} sees: a chest's contents changed in place are not one, nor is a
 * tool writing a chunk's sections itself. Only objects the editor's tools change, or that come and go: a name tag put
 * on one changes it unseen until a save reads it again.
 */
public final class SceneEditHistory implements SandboxLevel.BlockChanges {

    /** Most steps kept; Undo of an older one does nothing. */
    static final int KEPT = 1000;

    /**
     * Block changes kept, all steps together: a large paste is one step of a million changes, and a few pasted and
     * undone would fill the memory. Past it the oldest steps go.
     */
    static final int KEPT_CHANGES = 2_000_000;

    private static final int APPLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private record Before(BlockState state, @Nullable CompoundTag entity) {}

    record Change(
            BlockPos pos,
            BlockState before,
            @Nullable CompoundTag beforeEntity,
            BlockState after,
            @Nullable CompoundTag afterEntity) {}

    /**
     * An object's save before and after; null for one not there.
     *
     * @param name what the History calls it ({@link SceneObjects#name})
     */
    record ObjectChange(UUID id, @Nullable CompoundTag before, @Nullable CompoundTag after, String name) {}

    /** A step's name when what made it gives one (a paste), whatever it changed. */
    record Label(String key, String arg) {}

    record Step(int id, List<Change> changes, List<ObjectChange> objects, @Nullable Label label) {}

    private final SandboxLevel level;
    /** Unique among all edit levels ever made: a level's dimension is given again to one made later. */
    private final UUID id = UUID.randomUUID();

    private final SceneObjects objects;
    private final Map<BlockPos, Before> pending = new LinkedHashMap<>();
    /** Each object as it was before this tick's changes; empty for one that was not there. */
    private final Map<UUID, Optional<CompoundTag>> pendingObjects = new LinkedHashMap<>();
    /**
     * The entity of each object this history has changed or seen changed, held rather than looked up by id: one in a
     * chunk not yet shown — the tick a level is opened — is in the level, but no lookup by id finds it.
     */
    private final Map<UUID, Entity> entities = new HashMap<>();

    private final LinkedHashMap<Integer, Step> steps = new LinkedHashMap<>();
    private long keptChanges;

    private int nextId = 1;
    /** Putting a step back: not a change of its own. */
    private boolean applying;
    /** A paste going in over several ticks: what changes meanwhile is one step, made once it is in. */
    private boolean held;

    @Nullable
    private Label label;
    /** Counts every step and every undo and redo, so the editor knows its scene was changed since a save. */
    private int revision;

    SceneEditHistory(SandboxLevel level, SceneObjects objects) {
        this.level = level;
        this.objects = objects;
        level.listenToBlockChanges(this);
    }

    void stop() {
        held = false;
        level.listenToBlockChanges(null);
        pending.clear();
        pendingObjects.clear();
        entities.clear();
        steps.clear();
        keptChanges = 0;
    }

    int revision() {
        return revision;
    }

    /** What its step ids count within: 1 is the first step of every level. */
    UUID id() {
        return id;
    }

    @Override
    public void changing(BlockPos pos, BlockState before, @Nullable CompoundTag beforeEntity) {
        // what runs for a sequence's preview changed it: put back as the preview ends (doc 69 §36)
        if (!applying && !SequencePreviews.tookBlockChange(level, pos, before, beforeEntity)) {
            pending.putIfAbsent(pos, new Before(before, beforeEntity));
        }
    }

    /** {@code entity} about to be changed: noted as the object it is part of, a rider being saved with what it rides. */
    void objectChanging(Entity entity) {
        Entity object = entity.getRootVehicle();
        if (SequencePreviews.isBroughtIn(object)) {
            return;
        }
        if (applying) {
            return;
        }
        // one a preview plays on, taken out by its own script: it was as the scene has it, not as the sequence does
        CompoundTag before = SequencePreviews.savedAsItWas(object);
        CompoundTag save = before != null ? before : SceneObjects.save(object);
        if (save != null) {
            entities.put(object.getUUID(), object);
            pendingObjects.putIfAbsent(object.getUUID(), Optional.of(save));
        }
    }

    /**
     * {@code entity} loaded with its chunk, which the scene does not have: there all along (in a copy of a world, the
     * world's) and one of the objects from now on. Not a step.
     */
    void objectLoaded(Entity entity) {
        if (!applying && SceneObjects.isObject(entity) && objects.get(entity.getUUID()) == null) {
            CompoundTag save = SceneObjects.save(entity);
            if (save != null) {
                objects.put(entity.getUUID(), save);
            }
        }
    }

    /**
     * {@code entity} just taken out for good: noted if it is one of the objects. A rider is not: it was part of what it
     * rode, which whoever took it out noted, and has been let off it by now.
     */
    void objectRemoved(Entity entity) {
        UUID id = entity.getUUID();
        if (objects.get(id) != null || pendingObjects.containsKey(id)) {
            objectChanging(entity);
        }
    }

    /**
     * {@code entity} about to come into the level, made there rather than loaded: it was not there before, unless the
     * scene has it, made with its chunk as the level is generated.
     */
    void objectAdded(Entity entity) {
        if (!applying && SceneObjects.isObject(entity) && objects.get(entity.getUUID()) == null) {
            entities.put(entity.getUUID(), entity);
            pendingObjects.putIfAbsent(entity.getUUID(), Optional.empty());
        }
    }

    /** Names this tick's step {@code key} of {@code arg} in the History, whatever it changes. */
    void label(String key, String arg) {
        label = new Label(key, arg);
    }

    /** While held, no step is made: what changes is kept for the one made once it is let go. */
    void hold(boolean held) {
        this.held = held;
    }

    /** What changed since the last call, as a step for {@code owner}'s editor; nothing for no net change. */
    void flush(@Nullable ServerPlayer owner) {
        if (held) {
            return;
        }
        Label called = label;
        label = null;
        if (pending.isEmpty() && pendingObjects.isEmpty()) {
            return;
        }
        List<Change> changes = new ArrayList<>(pending.size());
        for (Map.Entry<BlockPos, Before> entry : pending.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState after = level.getBlockState(pos);
            CompoundTag afterEntity = blockEntitySave(pos);
            Before before = entry.getValue();
            if (after != before.state() || !Objects.equals(afterEntity, before.entity())) {
                changes.add(new Change(pos, before.state(), before.entity(), after, afterEntity));
            }
        }
        pending.clear();
        List<ObjectChange> objectChanges = new ArrayList<>(pendingObjects.size());
        for (Map.Entry<UUID, Optional<CompoundTag>> entry : pendingObjects.entrySet()) {
            UUID id = entry.getKey();
            Entity now = find(id);
            CompoundTag after = now == null ? null : SceneObjects.save(now);
            CompoundTag before = entry.getValue().orElse(null);
            if (!Objects.equals(before, after)) {
                // one taken out is named as it was
                Entity named = now != null ? now : entities.get(id);
                String name = named != null
                        ? SceneObjects.name(named)
                        : SceneObjects.describe(after != null ? after : Objects.requireNonNull(before));
                objectChanges.add(new ObjectChange(id, before, after, name));
                keep(id, after);
            }
        }
        pendingObjects.clear();
        entities.values().removeIf(Entity::isRemoved);
        if (changes.isEmpty() && objectChanges.isEmpty()) {
            return;
        }
        Step step = new Step(nextId++, changes, objectChanges, called);
        steps.put(step.id(), step);
        keptChanges += changes.size();
        forgetOldest();
        revision++;
        if (owner != null) {
            ESPackets.sendTo(owner, SceneEditPayloads.Step.of(id, step, revision));
        }
    }

    /** Drops the oldest steps past {@link #KEPT} or {@link #KEPT_CHANGES}, always keeping the newest. */
    private void forgetOldest() {
        Iterator<Step> oldest = steps.values().iterator();
        while ((steps.size() > KEPT || keptChanges > KEPT_CHANGES) && steps.size() > 1 && oldest.hasNext()) {
            keptChanges -= oldest.next().changes().size();
            oldest.remove();
        }
    }

    /** The block entities inside {@code box}, those still to be built too. Loads the chunks it reaches. */
    Set<BlockPos> blockEntitiesIn(BoundingBox box) {
        Set<BlockPos> found = new HashSet<>();
        SceneClips.columns(box).forEach(column -> {
            for (BlockPos pos : level.getChunk(column.x, column.z).getBlockEntitiesPos()) {
                if (box.isInside(pos)) {
                    found.add(pos.immutable());
                }
            }
        });
        return found;
    }

    /**
     * Notes the blocks at {@code positions} as they are, block entities and all, and empties their containers: about
     * to be built over. Placing a structure empties a container before this sees it; a block put over one spills it.
     */
    void keepAndEmpty(Collection<BlockPos> positions) {
        for (BlockPos pos : positions) {
            BlockEntity entity = level.getBlockEntity(pos);
            changing(pos, level.getBlockState(pos), entity == null ? null : entity.saveWithId(level.registryAccess()));
            Clearable.tryClear(entity);
        }
    }

    /** @return whether the step was still kept */
    boolean undo(int id) {
        return apply(id, false);
    }

    boolean redo(int id) {
        return apply(id, true);
    }

    private boolean apply(int id, boolean forward) {
        Step step = steps.get(id);
        if (step == null) {
            return false;
        }
        // a preview playing on one of them would put it back over the step as it closes
        step.objects().forEach(change -> SequencePreviews.beforeSceneEdit(level, change.id()));
        applying = true;
        try {
            List<Change> changes = step.changes();
            // undone last to first: what a change rested on is put back before it
            for (int i = 0; i < changes.size(); i++) {
                Change change = changes.get(forward ? i : changes.size() - 1 - i);
                put(
                        change.pos(),
                        forward ? change.after() : change.before(),
                        forward ? change.afterEntity() : change.beforeEntity());
            }
            for (ObjectChange change : step.objects()) {
                putObject(change.id(), forward ? change.after() : change.before());
            }
        } finally {
            applying = false;
        }
        revision++;
        return true;
    }

    private void put(BlockPos pos, BlockState state, @Nullable CompoundTag entity) {
        // a container's contents would otherwise spill as the block goes, as a structure clears it before placing
        Clearable.tryClear(level.getBlockEntity(pos));
        level.setBlock(pos, state, APPLY);
        if (entity != null) {
            BlockEntity placed = level.getBlockEntity(pos);
            if (placed != null) {
                placed.loadWithComponents(entity, level.registryAccess());
                placed.setChanged();
                level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** The object made again as {@code save}, or none for null; the one there now and its riders taken out first. */
    private void putObject(UUID id, @Nullable CompoundTag save) {
        Entity there = find(id);
        if (there != null) {
            takeOut(there);
        }
        entities.remove(id);
        if (save == null) {
            keep(id, null);
            return;
        }
        Entity made = EntityType.loadEntityRecursive(save.copy(), level, entity -> entity);
        if (made != null && level.tryAddFreshEntityWithPassengers(made)) {
            entities.put(id, made);
            keep(id, save);
        } else {
            EntityStudio.LOGGER.warn("[es] the scene's object {} could not be put back", id);
        }
    }

    /** {@code object} and what rides it taken out of the level; a player riding it let off, never taken out. */
    static void takeOut(Entity object) {
        for (Entity part : object.getSelfAndPassengers().toList()) {
            if (part instanceof Player) {
                part.stopRiding();
            } else {
                part.discard();
            }
        }
    }

    /** The object's entity in the level now, shown or not; null for one not there. */
    @Nullable
    private Entity find(UUID id) {
        Entity there = level.getEntity(id);
        if (there == null) {
            there = entities.get(id);
        }
        return there == null || there.isRemoved() ? null : there;
    }

    private void keep(UUID id, @Nullable CompoundTag save) {
        if (save == null) {
            objects.remove(id);
        } else {
            objects.put(id, save);
        }
    }

    @Nullable
    private CompoundTag blockEntitySave(BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity == null ? null : entity.saveWithId(level.registryAccess());
    }
}
