package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One step of a targeting preset</b> — Unreal's {@code UTargetingTask} ({@code TargetingTask.h}):
 * select targets, filter them, or sort them, reading and writing the request's results.
 *
 * <p>⚠️ <b>Stateless.</b> One task object serves every request made with its preset, in Unreal as here —
 * whatever a request needs to remember lives on the {@link TargetingRequest}, never on the task.
 *
 * <p>Java adds a task of its own by subclassing this and registering the kind
 * ({@link TargetingTaskTypes#register}); it then appears in the preset editor's add menu. That is what
 * Unreal's Blueprint {@code Simple} tasks are for.
 */
public abstract class TargetingTask implements IConfigurable, IPersistedSerializable {

    public abstract TargetingTaskTypes.Type<?> type();

    /**
     * Does the task's work on {@code request} — Unreal's {@code Execute}. Runs to completion: the queries
     * here are synchronous, so there is no {@code Executing} state to wait out (see {@link Targeting}).
     */
    public abstract void execute(TargetingRequest request);

    public CompoundTag save() {
        return serializeNBT(ESRegistries.lookup());
    }

    public void load(@Nullable CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            deserializeNBT(ESRegistries.lookup(), tag == null ? new CompoundTag() : tag);
        }
    }

    @Override
    public String toString() {
        return type().id();
    }
}
