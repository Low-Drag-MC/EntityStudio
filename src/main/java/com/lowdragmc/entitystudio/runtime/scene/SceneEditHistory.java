package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.simulation.SandboxLevel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * An edit level's block changes as the editor's history steps (doc 65 §10.4): every block about to change is noted as it
 * was, and what came of a tick's changes — one placement, one break, a command's whole fill — is one step. The
 * editor's Undo and Redo name a step; this puts its blocks back the one way or the other.
 *
 * <p>Only blocks that change, as a chunk's {@code setBlockState} sees them: a chest's contents changed in place are not a
 * block change, and neither is a tool writing a chunk's sections itself.
 */
public final class SceneEditHistory implements SandboxLevel.BlockChanges {

    /** Steps kept; an older one asked for is gone, and its Undo does nothing. */
    static final int KEPT = 1000;

    private static final int APPLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private record Before(BlockState state, @Nullable CompoundTag entity) {}

    record Change(
            BlockPos pos,
            BlockState before,
            @Nullable CompoundTag beforeEntity,
            BlockState after,
            @Nullable CompoundTag afterEntity) {}

    record Step(int id, List<Change> changes) {}

    private final SandboxLevel level;
    private final Map<BlockPos, Before> pending = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, Step> steps = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Step> eldest) {
            return size() > KEPT;
        }
    };
    private int nextId = 1;
    /** Putting a step's blocks back: not a change of its own. */
    private boolean applying;
    /** Counts every change to the level's blocks, so the editor knows its terrain was changed since a save. */
    private int revision;

    SceneEditHistory(SandboxLevel level) {
        this.level = level;
        level.listenToBlockChanges(this);
    }

    void stop() {
        level.listenToBlockChanges(null);
        pending.clear();
        steps.clear();
    }

    int revision() {
        return revision;
    }

    @Override
    public void changing(BlockPos pos, BlockState before, @Nullable CompoundTag beforeEntity) {
        if (!applying) {
            pending.putIfAbsent(pos, new Before(before, beforeEntity));
        }
    }

    /** What changed since the last call, as a step for {@code owner}'s editor; nothing for no net change. */
    void flush(@Nullable ServerPlayer owner) {
        if (pending.isEmpty()) {
            return;
        }
        List<Change> changes = new ArrayList<>(pending.size());
        for (Map.Entry<BlockPos, Before> entry : pending.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState after = level.getBlockState(pos);
            CompoundTag afterEntity = entitySave(pos);
            Before before = entry.getValue();
            if (after != before.state() || !Objects.equals(afterEntity, before.entity())) {
                changes.add(new Change(pos, before.state(), before.entity(), after, afterEntity));
            }
        }
        pending.clear();
        if (changes.isEmpty()) {
            return;
        }
        Step step = new Step(nextId++, changes);
        steps.put(step.id(), step);
        revision++;
        if (owner != null) {
            ESPackets.sendTo(owner, SceneEditPayloads.Step.of(level.dimension().location(), step, revision));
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

    @Nullable
    private CompoundTag entitySave(BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity == null ? null : entity.saveWithId(level.registryAccess());
    }
}
