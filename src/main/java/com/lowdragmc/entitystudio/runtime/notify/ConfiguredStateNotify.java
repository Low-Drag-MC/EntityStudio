package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.StateNotify;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;

/**
 * A {@link StateNotify} whose settings are its {@code @Configurable} fields — Unreal's
 * {@code UAnimNotifyState} subclass with {@code UPROPERTY(EditAnywhere)} members; see
 * {@link ConfiguredInstantNotify}.
 *
 * @param <S> what one open window remembers
 */
public abstract class ConfiguredStateNotify<S> extends StateNotify<S> implements IConfigurable, IPersistedSerializable {

    @Override
    public CompoundTag save() {
        return NotifyPersistence.save(this);
    }

    @Override
    public void load(CompoundTag tag) {
        NotifyPersistence.load(this, tag);
    }
}
